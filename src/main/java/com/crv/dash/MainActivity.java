package com.crv.dash;

import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.IOException;

public final class MainActivity extends Activity {
    private static final long PREVIEW_MS = 20_000;
    private static final long POLL_MS = 1000;
    private static final String NO_SONG = "No Media Playing";
    private static final int DEMO_DURATION_SECONDS = 222;
    private static final int DEMO_START_SECONDS = 48;
    private static final int DEMO_STEP_SECONDS = 4;
    private static MainActivity open;
    private final Handler main = new Handler();
    private final Runnable endPreview = () -> closePreview("Preview ended.");
    private HandlerThread readerThread;
    private Handler reader;
    private SongReader songs;
    private NavCard[] demoCards;
    private TextView songText;
    private TextView artistText;
    private TextView albumText;
    private TextView status;
    private TextView wirelessStatus;
    private TextView feedbackStatus;
    private Switch wirelessSwitch;
    private Button wifiTestButton;
    private Button updateButton;
    private TextView updateStatus;
    private final Runnable followSettings = new Runnable() {
        @Override public void run() {
            refreshSettings();
            main.postDelayed(this, POLL_MS);
        }
    };
    private Button previewButton;
    private Button demoButton;
    private Presentation preview;
    private ClusterView panel;
    private SongReader.Song song;
    private boolean demoPreview;
    private long demoStartedAt;
    private Bitmap demoArtwork;
    private int readingSession;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        open = this;
        songs = new SongReader(this);
        readerThread = new HandlerThread("cluster-data");
        readerThread.start();
        reader = new Handler(readerThread.getLooper());
        // The background card runs on its own, so the car's ignition state can show it without this screen.
        if (CardSettings.needsService(this)) startService(new Intent(this, CardService.class));

        ScrollView scroll = new ScrollView(this);
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(24), dp(20), dp(24), dp(20));
        scroll.addView(screen);

        wirelessSwitch = addSwitch(screen, "Wireless CarPlay", CardSettings.wireless(this));
        wirelessStatus = addHint(screen);
        wirelessSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked) WifiTest.password(this);
            CardSettings.setWireless(this, checked);
            settingsChanged();
        });

        Switch cardSwitch = addSwitch(screen, "Show card when the car starts", CardSettings.isEnabled(this));
        Switch feedback = addSwitch(screen, "Show track and volume changes on the card", CardSettings.feedback(this));
        feedbackStatus = addHint(screen);
        feedback.setEnabled(cardSwitch.isChecked() && StartupControl.hasFeedback());
        feedback.setOnCheckedChangeListener((button, checked) -> {
            CardSettings.setFeedback(this, checked);
            settingsChanged();
        });

        cardSwitch.setOnCheckedChangeListener((button, checked) -> {
            CardSettings.setEnabled(this, checked);
            feedback.setEnabled(checked && StartupControl.hasFeedback());
            settingsChanged();
        });

        songText = new TextView(this);
        songText.setTextSize(30);
        songText.setSingleLine();
        songText.setPadding(0, dp(16), 0, 0);
        screen.addView(songText);

        artistText = new TextView(this);
        artistText.setTextSize(18);
        screen.addView(artistText);

        albumText = new TextView(this);
        albumText.setTextSize(16);
        screen.addView(albumText);

        previewButton = new Button(this);
        previewButton.setText("Start 20-second preview");
        previewButton.setOnClickListener(view -> {
            if (preview == null) {
                showPreview(false);
            } else {
                closePreview("Preview stopped.");
            }
        });
        LinearLayout previewButtons = new LinearLayout(this);
        previewButtons.setOrientation(LinearLayout.HORIZONTAL);
        previewButtons.addView(previewButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        demoButton = new Button(this);
        demoButton.setText("Show demo");
        demoButton.setOnClickListener(view -> {
            if (preview == null) {
                showPreview(true);
            } else {
                closePreview("Demo ended.");
            }
        });
        previewButtons.addView(demoButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        screen.addView(previewButtons);

        Button skipFailedButton = new Button(this);
        skipFailedButton.setText("Skip didn't work");
        skipFailedButton.setOnClickListener(view -> {
            ButtonRecorder.markFailure();
            status.setText("Noted in the button log.");
        });
        wifiTestButton = new Button(this);
        wifiTestButton.setText("Wi-Fi test");
        wifiTestButton.setOnClickListener(view -> showWifiTest(scroll));

        updateButton = new Button(this);
        updateButton.setText("Update");
        updateButton.setOnClickListener(view -> {
            Updater.start(this);
            refreshSettings();
        });

        LinearLayout testButtons = new LinearLayout(this);
        testButtons.setOrientation(LinearLayout.HORIZONTAL);
        testButtons.addView(skipFailedButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        testButtons.addView(wifiTestButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        testButtons.addView(updateButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        screen.addView(testButtons);
        updateStatus = addHint(screen);

        status = new TextView(this);
        status.setTextSize(16);
        screen.addView(status);
        useFont(screen, ClusterView.typeface(this));
        setContentView(scroll);
        updateData(null);
        // The install script opens the screen this way. The result is at the bottom.
        if (getIntent().getBooleanExtra("updated", false)) {
            main.postDelayed(() -> scroll.smoothScrollTo(0, screen.getHeight()), 500);
        }
    }

    private Switch addSwitch(LinearLayout screen, String title, boolean checked) {
        Switch control = new Switch(this);
        control.setText(title);
        control.setChecked(checked);
        control.setTextSize(20);
        control.setMinHeight(dp(48));
        screen.addView(control);
        return control;
    }

    private TextView addHint(LinearLayout screen) {
        TextView hint = new TextView(this);
        hint.setTextSize(16);
        hint.setPadding(0, 0, 0, dp(8));
        screen.addView(hint);
        return hint;
    }

    private void settingsChanged() {
        // Send the final off transition too, so a running supervisor can release its resources.
        startService(new Intent(this, CardService.class));
        refreshSettings();
    }

    private void refreshSettings() {
        boolean wireless = CardSettings.wireless(this);
        String state = StartupControl.wirelessState();
        boolean testing = WifiTest.isRunning(this);
        wirelessSwitch.setEnabled(wireless || (StartupControl.hasWireless() && !testing));
        wifiTestButton.setEnabled(!wireless && !StartupControl.wirelessBusy());
        if (!StartupControl.hasWireless()) wirelessStatus.setText("Wireless components unavailable. Use USB.");
        else if (testing) wirelessStatus.setText("Waiting for the Wi-Fi test to finish.");
        else if ("stopping".equals(state)) wirelessStatus.setText("Restoring USB CarPlay…");
        else if (!wireless) wirelessStatus.setText("USB only. Enable wireless while parked with your paired iPhone unplugged.");
        else if ("connected".equals(state)) wirelessStatus.setText("Connected wirelessly. Switch off to use USB.");
        else if ("failed".equals(state)) wirelessStatus.setText("Could not restore CarPlay. Switch off and check the receiver.");
        else if ("wired".equals(state)) wirelessStatus.setText("Using USB mode. Wireless will try again next start.");
        else wirelessStatus.setText("Trying wireless. Connect USB for wired CarPlay.");

        updateStatus.setText(Updater.status(this));
        // Installing closes the app, which would interrupt these.
        updateButton.setEnabled(!Updater.isBusy() && !testing && !StartupControl.wirelessBusy());

        if (!CardSettings.isEnabled(this)) feedbackStatus.setText("Card off. Honda shows track and volume changes.");
        else if (!StartupControl.hasFeedback() || !CardSettings.feedback(this))
            feedbackStatus.setText("Select Navigation on the cluster for music. Honda shows popups.");
        else if (StartupControl.feedbackActive()) feedbackStatus.setText("Custom controls active on the Navigation page.");
        else feedbackStatus.setText("While parked, select Navigation and leave the buttons idle for a few seconds.");
    }

    /** A screen of its own for the access point test, with its instructions and progress. */
    private void showWifiTest(View mainScreen) {
        LinearLayout test = new LinearLayout(this);
        test.setOrientation(LinearLayout.VERTICAL);
        test.setPadding(dp(24), dp(16), dp(24), dp(16));

        TextView steps = new TextView(this);
        steps.setTextSize(18);
        steps.setText("The car leaves your hotspot and makes its own network for up to 3 minutes. "
                + "After tapping Start, on your iPhone open Settings, Wi-Fi and join:\n\n"
                + "Network:   " + WifiTest.SSID + "\n"
                + "Password:   " + WifiTest.password(this) + "\n\n"
                + "Wi-Fi then goes back to normal by itself.");
        test.addView(steps);

        TextView progress = new TextView(this);
        progress.setTextSize(20);
        progress.setPadding(0, dp(10), 0, dp(10));
        progress.setText(WifiTest.status(this));
        test.addView(progress);

        Button start = new Button(this);
        start.setText("Start");
        start.setOnClickListener(view -> {
            try {
                WifiTest.start(this);
                start.setEnabled(false);
                progress.setText("Starting...");
            } catch (IOException error) {
                progress.setText("Could not start the test: " + error.getMessage());
            }
        });
        Button back = new Button(this);
        back.setText("Back");

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.addView(start, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        buttons.addView(back, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        test.addView(buttons);

        Runnable follow = new Runnable() {
            @Override public void run() {
                String line = WifiTest.status(MainActivity.this);
                if (!line.isEmpty()) progress.setText(line);
                start.setEnabled(!WifiTest.isRunning(MainActivity.this));
                main.postDelayed(this, POLL_MS);
            }
        };
        back.setOnClickListener(view -> {
            main.removeCallbacks(follow);
            setContentView(mainScreen);
        });
        useFont(test, ClusterView.typeface(this));
        setContentView(test);
        // Left a moment before the first read, so a new test's "Starting..." is not replaced by an old result.
        main.postDelayed(follow, POLL_MS * 2);
    }

    @Override
    protected void onStart() {
        super.onStart();
        main.post(followSettings);
        songs.start();
        poll(++readingSession);
    }

    @Override
    protected void onStop() {
        ++readingSession;
        main.removeCallbacks(followSettings);
        reader.removeCallbacksAndMessages(null);
        closePreview("");
        songs.stop();
        updateData(null);
        super.onStop();
    }

    @Override
    protected void onPause() {
        // Never stay open in the background. At car off the head unit closes every open screen, and
        // force-stops the app of one that is slow to close. A force-stopped app gets no boot signal
        // and no service restart until someone taps its icon. CardService keeps running without this.
        // finish() belongs here: called from onStop, Android 4.2 leaves the screen half closed.
        if (!isChangingConfigurations()) finish();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (open == this) open = null;
        readerThread.quit();
        super.onDestroy();
    }

    /** Called at car off, a few seconds before the head unit starts closing open screens. */
    static void closeIfOpen() {
        if (open != null) open.finish();
    }

    private void poll(int session) {
        reader.post(() -> {
            SongReader.Song track = songs.read();
            main.post(() -> {
                if (session == readingSession) {
                    updateData(track);
                    main.postDelayed(() -> {
                        if (session == readingSession) poll(session);
                    }, POLL_MS);
                }
            });
        });
    }

    private void showPreview(boolean demo) {
        DisplayManager displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        Display display = displays.getDisplay(1);
        if (display == null || !display.isValid()) {
            status.setText("The cluster display is unavailable.");
            return;
        }

        Presentation candidate = new Presentation(this, display);
        candidate.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ClusterView content = new ClusterView(candidate.getContext());
        demoPreview = demo;
        if (demo) {
            demoStartedAt = SystemClock.elapsedRealtime();
            if (demoArtwork == null) demoArtwork = createDemoArtwork();
            if (demoCards == null) demoCards = DemoCards.create(this);
        }
        content.setData(demo ? demoSong() : song, demo ? demoNav() : null);
        candidate.setContentView(content);
        Window window = candidate.getWindow();
        window.setType(WindowManager.LayoutParams.TYPE_SYSTEM_ERROR);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setFormat(PixelFormat.TRANSLUCENT);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        candidate.setOnDismissListener(dialog -> {
            if (preview == candidate) closePreview("The cluster display closed.");
        });

        try {
            candidate.show();
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException error) {
            candidate.dismiss();
            demoPreview = false;
            status.setText("Android could not open the cluster preview.");
            return;
        }

        preview = candidate;
        panel = content;
        previewButton.setEnabled(!demo);
        demoButton.setEnabled(demo);
        if (demo) {
            demoButton.setText("Stop demo");
            status.setText("Demo preview shows sample navigation and music, and closes after 20 seconds.");
        } else {
            previewButton.setText("Stop preview");
            status.setText("Cluster preview will close after 20 seconds.");
        }
        main.postDelayed(endPreview, PREVIEW_MS);
    }

    private void closePreview(String message) {
        main.removeCallbacks(endPreview);
        Presentation showing = preview;
        preview = null;
        panel = null;
        demoPreview = false;
        if (showing != null) showing.dismiss();
        previewButton.setEnabled(true);
        demoButton.setEnabled(true);
        previewButton.setText("Start 20-second preview");
        demoButton.setText("Show demo");
        status.setText(message);
    }

    private void updateData(SongReader.Song track) {
        song = track;
        songText.setText(track == null ? NO_SONG : track.title);
        artistText.setText(track == null || track.artist == null ? "" : track.artist);
        albumText.setText(track == null || track.album == null ? "" : track.album);
        if (panel != null) {
            panel.setData(demoPreview ? demoSong() : song, demoPreview ? demoNav() : null);
        }
    }

    private SongReader.Song demoSong() {
        int elapsed = (int) ((SystemClock.elapsedRealtime() - demoStartedAt) / 1000);
        int position = (DEMO_START_SECONDS + elapsed) % DEMO_DURATION_SECONDS;
        return new SongReader.Song("Midnight Boulevard", "The Paper Satellites",
                "After the Rain", demoArtwork, position, DEMO_DURATION_SECONDS);
    }

    private NavCard demoNav() {
        long elapsed = (SystemClock.elapsedRealtime() - demoStartedAt) / 1000;
        return demoCards[(int) (elapsed / DEMO_STEP_SECONDS % demoCards.length)];
    }

    private Bitmap createDemoArtwork() {
        Bitmap bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, 0, 256, 256,
                Color.rgb(38, 69, 105), Color.rgb(224, 142, 104), Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, 256, 256, paint);
        paint.setShader(null);
        paint.setColor(Color.rgb(248, 201, 155));
        canvas.drawCircle(177, 84, 40, paint);
        paint.setColor(Color.rgb(30, 45, 72));
        canvas.drawRect(0, 169, 256, 256, paint);
        paint.setColor(Color.rgb(67, 83, 107));
        canvas.drawRect(0, 185, 256, 195, paint);
        paint.setColor(Color.rgb(164, 174, 173));
        canvas.drawRect(0, 213, 256, 216, paint);
        return bitmap;
    }

    /** Sets the typeface of every piece of text under a view, buttons and the switch included. */
    private static void useFont(View view, Typeface face) {
        if (view instanceof TextView) ((TextView) view).setTypeface(face);
        if (view instanceof Switch) ((Switch) view).setSwitchTypeface(face);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) useFont(group.getChildAt(i), face);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

}
