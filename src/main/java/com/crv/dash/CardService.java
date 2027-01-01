package com.crv.dash;

import android.app.Presentation;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

/**
 * Keeps the cluster card running in the background. The card is shown while the factory ignition value is
 * above zero (ACC or ON) and hidden when it is zero. It does not need the launcher activity to be open.
 *
 * Ignition states observed on the unit so far: 0 = off, 1 = accessory or on. ACC and ON both report 1.
 */
public final class CardService extends Service {
    private static final long POLL_MS = 1000;
    // After a skip, the song is read more often until the new one appears, so that the card changes on time.
    private static final long SKIP_DELAY_MS = 600;
    private static final long SKIP_POLL_MS = 200;

    // Automatic updates: one check each time the car starts. The head unit may join Wi-Fi after the engine
    // starts, so a check that cannot reach GitHub is tried again for a few minutes.
    private static final long AUTO_FIRST_MS = 30_000;
    private static final long AUTO_RETRY_MS = 60_000;
    private static final int AUTO_TRIES = 10;
    // Stops a restart of this service, or the app replacing itself, from checking again straight away.
    private static final long AUTO_MIN_GAP_MS = 10 * 60_000;

    private final Handler main = new Handler();
    private final Runnable autoUpdateTick = this::autoUpdate;
    private int lastIgnition = -1, autoTries;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            reconcile();
            if (presentation != null && !reading) refresh();
            main.postDelayed(this, POLL_MS);
        }
    };
    private final Runnable skipTick = new Runnable() {
        @Override public void run() {
            if (view == null || !view.isSkipping()) return;
            if (!reading) refresh();
            main.postDelayed(this, SKIP_POLL_MS);
        }
    };
    private HandlerThread readerThread;
    private Handler reader;
    private IgnitionReader ignition;
    private StartupControl startup;
    private LoudnessControl loudness;
    private ClusterPageReader page;
    private ButtonRecorder buttons;
    private HeadUnitBubbles bubbles;
    private boolean destroyed, reading, cardActive, audioRequested;
    private SongReader songs;
    private VehicleRangeReader range;
    private NavReader navigation;
    private JamOverlay jam;
    private SongReader.Song track;
    private NavCard navCard;
    private Presentation presentation;
    private ClusterView view;
    private void onVolume(int level) {
        main.post(() -> {
            if (showsFeedback()) view.showVolume(level);
        });
    }

    private void onSkip(int action) {
        main.post(() -> {
            if (!showsFeedback()) return;
            view.showSkip(action);
            main.removeCallbacks(skipTick);
            main.postDelayed(skipTick, SKIP_DELAY_MS);
        });
    }

    private void onEnter() {
        long pressedAt = SystemClock.elapsedRealtime();
        main.post(() -> {
            if (!showsFeedback()) return;
            reader.post(() -> {
                if (SystemClock.elapsedRealtime() - pressedAt < POLL_MS && ignition.state() > 0
                        && page.isNavigation() && CardSettings.isEnabled(this) && CardSettings.feedback(this)) {
                    songs.togglePlayback();
                }
            });
        });
    }

    private boolean showsFeedback() {
        return view != null && presentation.isShowing() && ignition.state() > 0
                && CardSettings.feedback(this) && page.isNavigation();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        IgnitionReader.append(System.currentTimeMillis() + " service created");
        LogService.sync(this);
        startup = new StartupControl(this);
        ignition = new IgnitionReader(this, () -> main.post(this::reconcile));
        page = new ClusterPageReader(this, this::reconcile);
        songs = new SongReader(this);
        loudness = new LoudnessControl(this, main, songs);
        range = new VehicleRangeReader(this, this::renderRange);
        jam = new JamOverlay(this, () -> navigation.captureAfterTap());
        navigation = new NavReader(this, card -> {
            navCard = card;
            render();
        }, jam);
        bubbles = new HeadUnitBubbles(this, navigation::hold);
        // A ban left behind by an earlier crash would keep the factory bar off.
        bubbles.recover();
        readerThread = new HandlerThread("card-data");
        readerThread.start();
        reader = new Handler(readerThread.getLooper());
        ignition.start();
        WifiTest.restoreIfAbandoned(this);
        main.post(tick);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        reconcile();
        if (!CardSettings.needsService(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        loudness.close();
        startup.wireless(false);
        startup.feedback(false, false, false);
        page.stop();
        hide();
        navigation.stop();
        jam.setEnabled(false);
        bubbles.stop();
        ignition.stop();
        songs.stop();
        range.close();
        if (buttons != null) buttons.stop();
        readerThread.quit();
        IgnitionReader.append(System.currentTimeMillis() + " service destroyed");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Reads the sources on the reader thread, then applies the result on the main thread. */
    private void refresh() {
        Presentation target = presentation;
        reading = true;
        reader.post(() -> {
            SongReader.Song read = ScreenCovers.follow(songs.read());
            main.post(() -> {
                reading = false;
                if (presentation != target) return;
                track = read;
                render();
            });
        });
    }

    // Do not wait for the vendor song reader. During CarPlay restarts its binder can block.
    private void reconcile() {
        if (destroyed) return;
        int state = ignition.state();
        boolean card = CardSettings.isEnabled(this);
        boolean feedback = card && CardSettings.feedback(this);
        boolean wireless = CardSettings.wireless(this);
        boolean showJam = state > 0 && CardSettings.jamQr(this);
        jam.setEnabled(showJam);
        trackIgnition(state);
        bubbles.update(CardSettings.bubbles(this) && state > 0);
        boolean wiredEffects = !wireless && LoudnessControl.supported();
        boolean compensate = wiredEffects && CardSettings.loudness(this);
        int[] eqGains = wiredEffects && CardSettings.equalizer(this) ? CardSettings.equalizerGains(this) : null;
        boolean wantsAudio = state > 0 && (card || compensate);
        // Starting again does nothing once connected, and retries a connection that was refused.
        if (wantsAudio) songs.start();
        else if (audioRequested) songs.stop();
        audioRequested = wantsAudio;
        loudness.update(compensate ? CardSettings.loudnessPreset(this) : 0, eqGains, state > 0);
        startup.wireless(wireless && state > 0 && !LoudnessControl.blocksWireless() && !WifiTest.isRunning(this));
        if (state == 0) MainActivity.closeIfOpen();
        // Only the wheel controls need this logcat process. Diagnostics has its own reader.
        if (feedback && state > 0 && buttons == null) {
            buttons = new ButtonRecorder(this::onVolume, this::onSkip, this::onEnter);
            buttons.start();
        } else if ((!feedback || state <= 0) && buttons != null) {
            buttons.stop();
            buttons = null;
        }
        if (!card || state <= 0) {
            range.update(false);
            startup.feedback(feedback, false, false);
            page.stop();
            hide();
            navigation.update(false, showJam);
            if (cardActive) {
                cardActive = false;
                ScreenCovers.follow(null);
                track = null;
            }
            if (!CardSettings.needsService(this)) stopSelf();
            return;
        }
        cardActive = true;
        page.start();
        if (presentation != null && !presentation.isShowing()) {
            navigation.stop();
            hide();
        }
        if (presentation == null) show();
        navigation.update(presentation != null, showJam);
        boolean visible = view != null && page.isNavigation();
        range.update(visible && CardSettings.showRange(this));
        if (view != null) {
            // The view includes the opaque page cover. Yield it during interruptions and page changes.
            view.setVisibility(visible ? android.view.View.VISIBLE : android.view.View.INVISIBLE);
            render();
            renderRange();
        }
        startup.feedback(feedback, view != null && buttons != null && buttons.isListening()
                && page.hasStatusConnection(), page.isClear());
    }

    /** Starts the automatic update check when the ignition goes on. */
    private void trackIgnition(int state) {
        boolean wasOn = lastIgnition > 0;
        lastIgnition = state;
        if ((state > 0) == wasOn) return;
        main.removeCallbacks(autoUpdateTick);
        if (state <= 0) return;
        long now = System.currentTimeMillis(), last = CardSettings.lastAutoUpdateCheck(this);
        autoTries = 0;
        // A clock that moved backwards cannot say how long ago it was, so check.
        if (last > now || now - last >= AUTO_MIN_GAP_MS) main.postDelayed(autoUpdateTick, AUTO_FIRST_MS);
    }

    private void autoUpdate() {
        if (destroyed || ignition.state() <= 0 || !CardSettings.autoUpdate(this) || ++autoTries > AUTO_TRIES) return;
        // Installing closes the app, which would interrupt these.
        boolean busy = WifiTest.isRunning(this) || StartupControl.wirelessBusy() || RangeInstaller.isBusy();
        if (busy || !Updater.start(this, true, reached -> {
            if (reached) CardSettings.setLastAutoUpdateCheck(this, System.currentTimeMillis());
            else main.postDelayed(autoUpdateTick, AUTO_RETRY_MS);
        })) {
            main.postDelayed(autoUpdateTick, AUTO_RETRY_MS);
        }
    }

    private void render() {
        if (view != null) view.setData(track, navCard, loudness.needsReplug());
    }

    private void renderRange() {
        if (view != null) view.setRange(range.latest());
    }

    private void show() {
        DisplayManager displays = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        Display display = displays.getDisplay(1);
        if (display == null || !display.isValid()) return; // retried on the next tick

        Presentation candidate = new Presentation(this, display);
        candidate.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ClusterView content = new ClusterView(candidate.getContext());
        candidate.setContentView(content);
        Window window = candidate.getWindow();
        window.setType(WindowManager.LayoutParams.TYPE_SYSTEM_ERROR);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setFormat(PixelFormat.TRANSLUCENT);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        try {
            candidate.show();
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException error) {
            candidate.dismiss();
            IgnitionReader.append(System.currentTimeMillis() + " card could not open: " + error);
            return;
        }
        presentation = candidate;
        view = content;
        IgnitionReader.append(System.currentTimeMillis() + " card shown");
    }

    private void hide() {
        if (presentation == null) return;
        navCard = null;
        presentation.dismiss();
        presentation = null;
        view = null;
        IgnitionReader.append(System.currentTimeMillis() + " card hidden");
    }
}
