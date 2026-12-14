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

    private final Handler main = new Handler();
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!CardSettings.isEnabled(CardService.this)) {
                stopSelf();
                return;
            }
            refresh();
            main.postDelayed(this, POLL_MS);
        }
    };
    private HandlerThread readerThread;
    private Handler reader;
    private IgnitionReader ignition;
    private SongReader songs;
    private NavReader navigation;
    private SongReader.Song track;
    private NavCard navCard;
    private Presentation presentation;
    private ClusterView view;

    @Override
    public void onCreate() {
        super.onCreate();
        if (!CardSettings.isEnabled(this)) {
            // Disabled in settings: do not read sources or show the card, even if Android restarted the service.
            IgnitionReader.append(System.currentTimeMillis() + " service skipped, card disabled");
            stopSelf();
            return;
        }
        IgnitionReader.append(System.currentTimeMillis() + " service created");
        ignition = new IgnitionReader(this);
        songs = new SongReader(this);
        navigation = new NavReader(this, card -> main.post(() -> {
            // A result already on its way when the card was hidden must not come back later.
            if (presentation == null) return;
            navCard = card;
            render();
        }));
        readerThread = new HandlerThread("card-data");
        readerThread.start();
        reader = new Handler(readerThread.getLooper());
        ignition.start();
        songs.start();
        main.post(tick);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!CardSettings.isEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (readerThread == null) {
            super.onDestroy();
            return;
        }
        main.removeCallbacksAndMessages(null);
        hide();
        ignition.stop();
        songs.stop();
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
        reader.post(() -> {
            SongReader.Song read = songs.read();
            main.post(() -> apply(read));
        });
    }

    private void apply(SongReader.Song read) {
        track = read;
        boolean on = ignition.state() > 0;
        if (on && presentation == null) show();
        if (!on && presentation != null) {
            hide();
            MainActivity.closeIfOpen(); // see MainActivity.onPause
        }
        render();
    }

    private void render() {
        if (view != null) view.setData(track, navCard);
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
        navigation.start();
        IgnitionReader.append(System.currentTimeMillis() + " card shown");
    }

    private void hide() {
        if (presentation == null) return;
        navigation.stop();
        navCard = null;
        presentation.dismiss();
        presentation = null;
        view = null;
        IgnitionReader.append(System.currentTimeMillis() + " card hidden");
    }
}
