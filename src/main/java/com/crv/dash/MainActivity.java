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
import android.widget.Switch;
import android.widget.TextView;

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
        if (CardSettings.isEnabled(this)) startService(new Intent(this, CardService.class));

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(24), dp(20), dp(24), dp(20));
        TextView instructions = new TextView(this);
        instructions.setText("While parked, select the Navigation page in the driver cluster.");
        instructions.setTextSize(17);
        screen.addView(instructions);

        Switch cardSwitch = new Switch(this);
        cardSwitch.setText("Show card when the car starts");
        cardSwitch.setChecked(CardSettings.isEnabled(this));
        cardSwitch.setOnCheckedChangeListener((button, checked) -> {
            CardSettings.setEnabled(this, checked);
            Intent card = new Intent(this, CardService.class);
            if (checked) {
                startService(card);
                status.setText("The card is on. It will show while the car is on and start with the car.");
            } else {
                stopService(card);
                status.setText("The card is off. It will not show or start with the car.");
            }
        });
        screen.addView(cardSwitch);

        songText = new TextView(this);
        songText.setTextSize(30);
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

        status = new TextView(this);
        status.setTextSize(16);
        screen.addView(status);
        useFont(screen, ClusterView.typeface(this));
        setContentView(screen);
        updateData(null);
    }

    @Override
    protected void onStart() {
        super.onStart();
        songs.start();
        poll(++readingSession);
    }

    @Override
    protected void onStop() {
        ++readingSession;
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
