package com.crv.dash;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.List;

/**
 * Re-skins the factory climate screen. Dashi draws a new picture over all of it, the factory top bar included, and
 * lets every touch on a control pass straight through to the factory control underneath, so the buttons do exactly
 * what they always did.
 *
 * What the controls currently show is read back from the screen itself, through a few single-pixel holes in the
 * picture (see ClimateState). A tap is shown at once and confirmed by the next reading. When the factory screen can no
 * longer be made out, because something else has come up over it, the picture goes away. Works with or without
 * CarPlay. Main thread, except the reading threads, which only post back.
 */
final class ClimateScreen implements HeaderListener.Listener {
    /** Told when the picture goes up and comes down, so that the factory bar can be held back meanwhile. */
    interface Cover {
        void onCovered(boolean covered);
    }

    private static final String TAG = "CrvClimate";
    private static final String PACKAGE = "com.mitsubishielectric.ada.app.aircon";
    private static final long WATCH_MS = 50;
    private static final long READ_MS = 220;
    private static final long FAILED_MS = 3000;
    /** How long a tap is trusted over what the factory screen shows, which takes a moment to repaint. */
    private static final long REPAINT_MS = 650;
    /** Unclear readings in a row before the picture is taken away. A few are normal while the screen opens. */
    private static final int LOST_READINGS = 4;
    private static final int FRAME_BYTES = 12 + NavParser.FRAME_WIDTH * NavParser.FRAME_HEIGHT * 4;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Cover cover;
    private final HeaderListener temperatures;
    private final TouchReader presses = new TouchReader((x, y) -> main.post(() -> tapped(x, y)));
    private final WindowManager windows;
    private boolean wanted, watching, attached;
    private ClimateView view;
    private View headerShield;
    private ClimateState state;
    private Bitmap[] icons;
    private boolean iconsLoaded;
    private long tappedAt;
    private HandlerThread thread;
    private Handler reader;
    private int unclear;
    private String passenger, driver;
    // Bumped whenever the reading thread should give up what it is doing.
    private volatile int generation;

    ClimateScreen(Context context, Cover cover) {
        this.cover = cover;
        this.context = context.getApplicationContext();
        windows = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        temperatures = new HeaderListener(context, this);
    }

    /** Called every second. `wanted` is the setting combined with the ignition being on. */
    void update(boolean shouldRun) {
        wanted = shouldRun;
        if (wanted && !watching) {
            watching = true;
            String[] saved = CardSettings.temperatures(context);
            passenger = saved[0];
            driver = saved[1];
            // Prepare the picture now, so that it is ready the moment the screen opens.
            if (view == null) {
                view = new ClimateView(context, ClusterView.typeface(context));
                view.setIcons(factoryIcons());
            }
            temperatures.start();
            main.post(watch);
        } else if (!wanted && watching) {
            stop();
        }
    }

    void stop() {
        wanted = false;
        watching = false;
        main.removeCallbacks(watch);
        temperatures.stop();
        leave();
    }

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (!watching) return;
            boolean front = inFront(context);
            if (front && thread == null) {
                begin();
                // Cover the factory screen at once. What the controls show is filled in by the first reading.
                show();
            } else if (!front && thread != null) {
                leave();
            }
            remember(temperatures.passenger(), temperatures.driver());
            if (attached) view.updateClock();
            main.postDelayed(this, WATCH_MS);
        }
    };

    static boolean inFront(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningTaskInfo> tasks = manager.getRunningTasks(1);
        return tasks != null && !tasks.isEmpty() && tasks.get(0).topActivity != null
                && PACKAGE.equals(tasks.get(0).topActivity.getPackageName());
    }

    /** The climate screen has just come to the front: start reading it. */
    private void begin() {
        state = null;
        unclear = 0;
        tappedAt = 0;
        view.reset();
        view.setTemperatures(passenger, driver, false);
        presses.start();
        int mine = ++generation;
        thread = new HandlerThread("climate-read");
        thread.start();
        reader = new Handler(thread.getLooper());
        reader.post(new Reading(mine));
    }

    private void leave() {
        generation++;
        presses.stop();
        if (thread != null) {
            reader.removeCallbacksAndMessages(null);
            thread.quit();
            thread = null;
            reader = null;
        }
        detach();
        state = null;
    }

    private final class Reading implements Runnable {
        private final int mine;
        private byte[] frame;
        private int failures;

        Reading(int mine) {
            this.mine = mine;
        }

        @Override public void run() {
            if (mine != generation) return;
            if (frame == null) frame = new byte[FRAME_BYTES];
            long started = SystemClock.elapsedRealtime();
            long delay = READ_MS;
            try {
                NavReader.capture(frame, main);
                failures = 0;
                final ClimateState read = ClimateState.read(frame, 12);
                main.post(() -> reading(mine, read, started));
            } catch (IOException | RuntimeException error) {
                if (mine != generation) return;
                if (failures++ == 0) {
                    Log.w(TAG, "Could not read the climate screen", error);
                    // Capture itself failed. Uncover the factory screen while waiting for a readable frame.
                    main.post(() -> {
                        if (mine == generation) lostScreen();
                    });
                }
                if (failures >= 3) delay = FAILED_MS;
            }
            // Read the field once. leave() clears it on the main thread, so a check followed by a separate use can fail.
            Handler next = reader;
            if (mine == generation && next != null) next.postDelayed(this, delay);
        }
    }

    private void reading(int mine, ClimateState read, long started) {
        if (mine != generation) return;
        if (read == null) {
            // Not the climate screen after all: a camera, a call or a message is over it. Never hide that.
            if (++unclear == LOST_READINGS) lostScreen();
            return;
        }
        unclear = 0;
        show();
        // A reading that began before the last tap may still show the screen as it was.
        if (state != null && started < tappedAt + REPAINT_MS) return;
        state = read;
        view.setState(read);
    }

    private void lostScreen() {
        detach();
        state = null;
        view.reset();
    }

    /** The car only sends temperatures when they change, so the last ones are kept for the next start. */
    private void remember(String newPassenger, String newDriver) {
        if (newPassenger == null || newDriver == null
                || newPassenger.equals(passenger) && newDriver.equals(driver)) return;
        passenger = newPassenger;
        driver = newDriver;
        CardSettings.setTemperatures(context, passenger, driver);
        view.setTemperatures(passenger, driver, attached);
    }

    @Override public void onTemps(String newPassenger, String newDriver, boolean passengerChanged,
            boolean driverChanged) {
        remember(newPassenger, newDriver);
    }

    @Override public void onFan(int level) {
        // The car reports the new speed before the factory screen has redrawn.
        if (!attached || state == null || level > ClimateState.FAN_STEPS) return;
        expect(new ClimateState(state.acOn, state.acOff, state.mode, level));
    }

    @Override public void onVolume(int level) {
        if (attached) view.showVolume(level);
    }

    private void show() {
        if (attached) return;
        if (headerShield == null) headerShield = new View(context);
        // The picture takes no touch and no focus: the factory screen underneath keeps both.
        int quiet = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        WindowManager.LayoutParams picture = new WindowManager.LayoutParams(ClimateView.WIDTH, ClimateView.HEIGHT,
                WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
                quiet | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        picture.gravity = Gravity.TOP | Gravity.LEFT;
        // The hidden factory top bar must not react to a touch, so a clear window over it takes those.
        WindowManager.LayoutParams shield = new WindowManager.LayoutParams(ClimateView.WIDTH,
                ClimateView.FACTORY_HEADER, WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
                quiet | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        shield.gravity = Gravity.TOP | Gravity.LEFT;
        try {
            windows.addView(view, picture);
            attached = true;
            windows.addView(headerShield, shield);
            cover.onCovered(true);
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not open the climate window", error);
            detach();
        }
    }

    /**
     * The airflow pictures from the factory climate app, taken from the copy installed on the head unit so that Dashi
     * does not carry them. Null if they cannot be read, and Dashi draws its own.
     */
    private Bitmap[] factoryIcons() {
        if (iconsLoaded) return icons;
        iconsLoaded = true;
        String[] names = {"dush", "dush_floor", "floor", "defroster_floor"};
        ZipFile apk = null;
        try {
            apk = new ZipFile(context.getPackageManager().getApplicationInfo(PACKAGE, 0).sourceDir);
            Bitmap[] found = new Bitmap[names.length];
            for (int i = 0; i < names.length; i++) {
                ZipEntry entry = apk.getEntry("res/drawable/icon_aircon_" + names[i] + "_common_normal.png");
                if (entry == null) return null;
                InputStream stream = apk.getInputStream(entry);
                try {
                    found[i] = BitmapFactory.decodeStream(stream);
                } finally {
                    stream.close();
                }
                if (found[i] == null) return null;
            }
            icons = found;
        } catch (IOException | RuntimeException | android.content.pm.PackageManager.NameNotFoundException error) {
            Log.w(TAG, "Could not read the factory airflow pictures", error);
        } finally {
            if (apk != null) try { apk.close(); } catch (IOException ignored) { }
        }
        return icons;
    }

    private void detach() {
        if (!attached) return;
        attached = false;
        if (headerShield.getParent() != null) removeQuietly(headerShield);
        if (view.getParent() != null) removeQuietly(view);
        cover.onCovered(false);
    }

    private void removeQuietly(View window) {
        try {
            windows.removeView(window);
        } catch (RuntimeException alreadyGone) {
            Log.w(TAG, "The climate window was already gone", alreadyGone);
        }
    }

    private void tapped(int x, int y) {
        if (!attached || state == null) return;
        expect(state.tapped(x, y));
    }

    /** Shows what is about to be true, until a reading taken after the factory screen has redrawn. */
    private void expect(ClimateState next) {
        if (next.same(state)) return;
        tappedAt = SystemClock.elapsedRealtime();
        state = next;
        view.setState(next);
    }
}
