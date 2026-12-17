package com.crv.dash;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * Watches the CarPlay screen for the Apple Maps direction banner while CarPlay is in front.
 *
 * Each pass takes one raw frame with the system's screencap tool, run through su because an ordinary app
 * may not capture the screen. The command is fixed and only reads. Frames stay in memory: nothing is
 * saved or sent anywhere.
 */
final class NavReader {
    /** Receives changes on the capture thread. A null card means there is no banner to show. */
    interface Listener {
        void onNavChanged(NavCard card);
    }

    private static final String TAG = "ClusterNav";
    private static final String CARPLAY_PACKAGE = "com.mitsubishielectric.ada.app.carplay";
    private static final String SU = "/system/xbin/su";
    private static final long INTERVAL_MS = 600;
    private static final long IDLE_MS = 1500;
    private static final long FAILED_MS = 15_000;
    // A banner stays through a brief miss (an animation, a popup), then is removed.
    private static final long KEEP_MS = 2500;
    // While the head unit's bar hides the banner, the last one stays, but not so long that it goes stale.
    private static final long COVERED_MS = 10_000;
    private static final long CAPTURE_TIMEOUT_MS = 5000;
    private static final int HEADER = 12;
    private static final int FORMAT_RGBA_8888 = 1;

    private final Context context;
    private final Listener listener;
    private final byte[] frame = new byte[HEADER + NavParser.FRAME_WIDTH * NavParser.FRAME_HEIGHT * 4];
    private NavParser parser;
    private HandlerThread thread;
    private Handler handler;
    private Handler watchdog;
    private volatile boolean running;
    private int shownSignature;
    private boolean shown;
    private long lastSeen;
    private long coveredSince;
    private volatile long holdUntil;
    private int failures;

    NavReader(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    void start() {
        if (running) return;
        running = true;
        shown = false;
        coveredSince = 0;
        failures = 0;
        watchdog = new Handler(context.getMainLooper());
        thread = new HandlerThread("nav-capture");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(pass);
    }

    /**
     * Leaves the screen alone for a while, as when one of Dashi's own bubbles covers part of CarPlay. The banner
     * stays as it is and is not read again until this ends. May be called from any thread.
     */
    void hold(long milliseconds) {
        holdUntil = Math.max(holdUntil, SystemClock.elapsedRealtime() + milliseconds);
    }

    void stop() {
        if (!running) return;
        running = false;
        handler.removeCallbacksAndMessages(null);
        thread.quit();
    }

    private final Runnable pass = new Runnable() {
        @Override public void run() {
            if (!onCurrentThread()) return; // left over from before a stop
            long delay = INTERVAL_MS;
            try {
                if (!carPlayInFront(context)) {
                    publish(null);
                    delay = IDLE_MS;
                } else if (SystemClock.elapsedRealtime() < holdUntil) {
                    lastSeen = SystemClock.elapsedRealtime();
                } else {
                    if (parser == null) parser = createParser(context);
                    capture(frame, watchdog);
                    failures = 0;
                    NavParser.Banner banner = parser.parse(frame, HEADER);
                    long now = SystemClock.elapsedRealtime();
                    if (banner == NavParser.Banner.COVERED) {
                        if (coveredSince == 0) coveredSince = now;
                        if (now - coveredSince < COVERED_MS) lastSeen = now;
                        else publish(null);
                    } else if (banner != null) {
                        coveredSince = 0;
                        lastSeen = now;
                        publish(banner);
                    } else if (now - lastSeen > KEEP_MS) {
                        publish(null);
                    }
                }
            } catch (IOException | RuntimeException error) {
                if (failures++ == 0) Log.w(TAG, "Could not read the CarPlay screen", error);
                if (failures >= 3) {
                    publish(null);
                    delay = FAILED_MS;
                }
            }
            if (onCurrentThread()) handler.postDelayed(this, delay);
        }
    };

    private boolean onCurrentThread() {
        return running && Thread.currentThread() == thread;
    }

    private void publish(NavParser.Banner banner) {
        if (banner == null) {
            if (!shown) return;
            shown = false;
            Log.i(TAG, "Banner removed");
            listener.onNavChanged(null);
            return;
        }
        int signature = banner.signature();
        if (shown && signature == shownSignature) return;
        if (!shown) Log.i(TAG, "Banner found, " + (banner.multiView ? "multi-view" : "full screen"));
        shown = true;
        shownSignature = signature;
        listener.onNavChanged(NavCard.from(banner));
    }

    static boolean carPlayInFront(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningTaskInfo> tasks = manager.getRunningTasks(1);
        return tasks != null && !tasks.isEmpty() && tasks.get(0).topActivity != null
                && CARPLAY_PACKAGE.equals(tasks.get(0).topActivity.getPackageName());
    }

    static NavParser createParser(Context context) throws IOException {
        return new NavParser(label(context, "nav/arrival_card.png"), label(context, "nav/arrival_pill.png"));
    }

    private static NavParser.Gray label(Context context, String asset) throws IOException {
        InputStream stream = context.getAssets().open(asset);
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bitmap = BitmapFactory.decodeStream(stream, null, options);
            if (bitmap == null) throw new IOException("Unreadable asset " + asset);
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            int[] pixels = new int[width * height];
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
            for (int i = 0; i < pixels.length; i++) pixels[i] = Color.red(pixels[i]);
            return new NavParser.Gray(width, height, pixels);
        } finally {
            stream.close();
        }
    }

    /** Fills the buffer with screencap's raw output for the head-unit screen: a 12-byte header and RGBA pixels. */
    static void capture(byte[] buffer, Handler watchdog) throws IOException {
        final Process process = new ProcessBuilder(SU, "-c", "screencap").start();
        // If su waits for an approval that never comes, end it instead of blocking forever.
        Runnable kill = new Runnable() {
            @Override public void run() {
                process.destroy();
            }
        };
        watchdog.postDelayed(kill, CAPTURE_TIMEOUT_MS);
        try {
            close(process.getOutputStream());
            new DataInputStream(process.getInputStream()).readFully(buffer);
            if (intAt(buffer, 0) != NavParser.FRAME_WIDTH || intAt(buffer, 4) != NavParser.FRAME_HEIGHT
                    || intAt(buffer, 8) != FORMAT_RGBA_8888) {
                throw new IOException("Unexpected screen format " + intAt(buffer, 0) + "x" + intAt(buffer, 4)
                        + " type " + intAt(buffer, 8));
            }
        } finally {
            watchdog.removeCallbacks(kill);
            // Close every pipe: one process is started per frame, so a leak would add up quickly.
            close(process.getInputStream());
            close(process.getErrorStream());
            close(process.getOutputStream());
            process.destroy();
        }
    }

    private static void close(Closeable stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // Already closed.
        }
    }

    private static int intAt(byte[] bytes, int at) {
        return (bytes[at] & 0xff) | (bytes[at + 1] & 0xff) << 8 | (bytes[at + 2] & 0xff) << 16
                | (bytes[at + 3] & 0xff) << 24;
    }
}
