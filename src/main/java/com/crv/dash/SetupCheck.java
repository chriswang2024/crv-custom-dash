package com.crv.dash;

import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.net.UnknownHostException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Looks at everything the card depends on and says what is wrong in plain words. It changes nothing on the unit.
 *
 * The state is static, like Updater's, because the root app's popup pauses the screen while the check waits for it,
 * and a check that is still running has to be found again when the screen comes back.
 */
final class SetupCheck {
    private static final String TAG = "CrvSetup";
    private static final String SU = "/system/xbin/su";
    static final File REPORT = new File("/sdcard/crv-dash/setup-report.txt");
    // Long enough to read the root app's popup and tap Allow.
    private static final long ROOT_WAIT_MS = 40_000;
    private static final long SCREEN_WAIT_MS = 10_000;
    private static final long CAR_WAIT_MS = 4_000;
    private static final int RGBA_8888 = 1;

    static final int PENDING = 0, RUNNING = 1, OK = 2, WARN = 3, FAIL = 4, SKIPPED = 5;
    static final int ROOT = 0, CLUSTER = 1, CAR = 2, SCREEN = 3, INTERNET = 4;

    static final class Item {
        final String name;
        /** What the check is for, shown before it has run. */
        final String purpose;
        volatile int state = PENDING;
        /** The short answer, on the right of the row. */
        volatile String result = "";
        /** A sentence about what to do, for anything that is not fine. */
        volatile String detail = "";

        Item(String name, String purpose) {
            this.name = name;
            this.purpose = purpose;
        }
    }

    static final Item[] ITEMS = {
        new Item("Root access", "Needed for turn directions and updates"),
        new Item("Instrument cluster", "Where Dashi shows music and directions"),
        new Item("Car data", "Ignition and the music source"),
        new Item("CarPlay screen", "Needed to copy the turn directions"),
        new Item("Internet", "Only needed for updates"),
    };

    private static volatile boolean running;
    private static volatile boolean everRun;
    private static volatile long finishedAt;

    private SetupCheck() {
    }

    static boolean isRunning() {
        return running;
    }

    /** Whether a check has finished in this run of the app, so that there is something to show. */
    static boolean hasResults() {
        return everRun && !running;
    }

    /** How many rows are not fine. A skipped row is not counted: it is waiting on one that is. */
    static int problems() {
        int count = 0;
        for (Item item : ITEMS) if (item.state == WARN || item.state == FAIL) count++;
        return count;
    }

    static synchronized void start(Context context) {
        if (running) return;
        running = true;
        everRun = true;
        for (Item item : ITEMS) {
            item.state = PENDING;
            item.result = "";
            item.detail = "";
        }
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                checkRoot();
                checkCluster(app);
                checkCar(app);
                checkScreen();
                checkInternet(app);
            } catch (RuntimeException error) {
                Log.w(TAG, "Setup check failed", error);
            } finally {
                for (Item item : ITEMS) {
                    if (item.state == RUNNING || item.state == PENDING) {
                        item.state = WARN;
                        item.result = "Not checked";
                        item.detail = "The check stopped early. Check again.";
                    }
                }
                finishedAt = System.currentTimeMillis();
                CardSettings.setSetupResult(app, problems() == 0 ? 1 : 2);
                running = false;
            }
        }, "setup-check").start();
    }

    private static void set(int which, int state, String result, String detail) {
        Item item = ITEMS[which];
        item.result = result;
        item.detail = detail;
        item.state = state;
    }

    // ---- the checks ----

    private static void checkRoot() {
        ITEMS[ROOT].state = RUNNING;
        ITEMS[ROOT].detail = "Waiting for you to tap Allow on the popup";
        try {
            Process process = new ProcessBuilder(SU, "-c", "id").redirectErrorStream(true).start();
            process.getOutputStream().close();
            long end = SystemClock.elapsedRealtime() + ROOT_WAIT_MS;
            Integer code = null;
            while (code == null && SystemClock.elapsedRealtime() < end) {
                try {
                    code = process.exitValue();
                } catch (IllegalThreadStateException stillWaiting) {
                    sleep(100);
                }
            }
            if (code == null) {
                process.destroy();
                set(ROOT, FAIL, "No answer", "Nothing allowed it. If a popup appeared, tap Allow. Otherwise open your root "
                        + "app and set this app (com.crv.dash) to Allow.");
                return;
            }
            String output = read(process.getInputStream(), 512);
            process.destroy();
            if (code == 0 && output.contains("uid=0")) {
                set(ROOT, OK, "Granted", "");
            } else {
                set(ROOT, FAIL, "Denied", "Not allowed. Open your root app and set this app (com.crv.dash) to Allow.");
            }
        } catch (IOException missing) {
            set(ROOT, FAIL, "Not found", "This head unit does not look rooted, so turn directions and updates cannot work.");
        }
    }

    private static void checkCluster(Context context) {
        ITEMS[CLUSTER].state = RUNNING;
        DisplayManager displays = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        Display display = displays.getDisplay(1);
        if (display == null || !display.isValid()) {
            set(CLUSTER, FAIL, "Not found", "This unit has no second display, so the card has nowhere to appear.");
            return;
        }
        Point size = new Point();
        display.getSize(size);
        set(CLUSTER, OK, size.x + " × " + size.y, "");
    }

    private static void checkCar(Context context) {
        ITEMS[CAR].state = RUNNING;
        IgnitionReader ignition = new IgnitionReader(context, () -> { });
        SongReader songs = new SongReader(context);
        int state = -1;
        boolean music = false;
        try {
            ignition.start();
            songs.start();
            long end = SystemClock.elapsedRealtime() + CAR_WAIT_MS;
            while (SystemClock.elapsedRealtime() < end) {
                state = ignition.state();
                music = songs.connected();
                if (state >= 0 && music) break;
                sleep(150);
            }
        } finally {
            ignition.stop();
            songs.stop();
        }
        if (state < 0 && !music) {
            set(CAR, FAIL, "No answer", "The car's own services did not answer. This app is made for one Honda head unit.");
        } else if (state < 0) {
            set(CAR, WARN, "Ignition unknown", "The music source answered but the ignition did not. The card may not "
                    + "appear by itself.");
        } else if (!music) {
            set(CAR, WARN, "No music source", "The ignition answered but the music source did not. Song details "
                    + "will be missing.");
        } else if (state == 0) {
            set(CAR, WARN, "Ignition off", "Turn the car on, or to accessory, then check again.");
        } else {
            set(CAR, OK, "Ignition on · music ready", "");
        }
    }

    private static void checkScreen() {
        if (ITEMS[ROOT].state != OK) {
            set(SCREEN, SKIPPED, "Skipped", "Skipped until root access is allowed");
            return;
        }
        ITEMS[SCREEN].state = RUNNING;
        final byte[] header = new byte[12];
        final boolean[] read = new boolean[1];
        try {
            final Process process = new ProcessBuilder(SU, "-c", "screencap").start();
            try {
                process.getOutputStream().close();
                // Only the 12-byte header is needed. The picture itself is never read or kept.
                Thread reader = new Thread(() -> {
                    try {
                        new DataInputStream(process.getInputStream()).readFully(header);
                        read[0] = true;
                    } catch (IOException ended) {
                        // No header: reported below.
                    }
                }, "setup-screen");
                reader.start();
                try {
                    reader.join(SCREEN_WAIT_MS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            } finally {
                process.destroy();
            }
        } catch (IOException failed) {
            Log.w(TAG, "screencap unavailable", failed);
        }
        if (!read[0]) {
            set(SCREEN, FAIL, "No picture", "The screen could not be read. Check that root access is allowed, then try again.");
            return;
        }
        int width = intAt(header, 0), height = intAt(header, 4), format = intAt(header, 8);
        if (width != NavParser.FRAME_WIDTH || height != NavParser.FRAME_HEIGHT || format != RGBA_8888) {
            set(SCREEN, FAIL, "Unexpected size", "The screen is " + width + " × " + height + ". Turn directions "
                    + "expect " + NavParser.FRAME_WIDTH + " × " + NavParser.FRAME_HEIGHT + ".");
        } else {
            set(SCREEN, OK, "Readable", "");
        }
    }

    private static void checkInternet(Context context) {
        ITEMS[INTERNET].state = RUNNING;
        try {
            String name = Updater.installedName(context);
            UpdateInfo latest = Updater.latest(Updater.connect(context), UpdateChannel.installed(name));
            int mine = Updater.installedVersion(context);
            if (latest.version > mine) set(INTERNET, OK, "Reachable · update " + latest.name + " ready", "");
            else set(INTERNET, OK, "Reachable · version " + name, "");
        } catch (UnknownHostException offline) {
            set(INTERNET, WARN, "Not connected", "No Wi-Fi yet. Only updates need it. The card works without.");
        } catch (IOException | RuntimeException error) {
            set(INTERNET, WARN, "Unreachable", "Wi-Fi is on but GitHub did not answer. Only updates need it. "
                    + "The card works without.");
        }
    }

    // ---- the report ----

    /** The results as plain text, for whoever is helping. Holds nothing about the owner or the car. */
    static String report(Context context) {
        StringBuilder text = new StringBuilder("Dashi setup report\n");
        text.append("Checked: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date(finishedAt == 0 ? System.currentTimeMillis() : finishedAt))).append('\n');
        text.append("App: ").append(Updater.installedName(context)).append(" (build ")
                .append(Updater.installedVersion(context)).append(")\n");
        text.append("Unit: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ")
                .append(Build.VERSION.RELEASE).append("\n\n");
        String[] words = {"Not run", "Running", "OK", "Attention", "Failed", "Skipped"};
        for (Item item : ITEMS) {
            text.append(item.name).append(": ").append(words[item.state]);
            if (!item.result.isEmpty() && !item.result.equals(words[item.state])) text.append(" - ").append(item.result);
            if (!item.detail.isEmpty() && item.state != OK) text.append("\n    ").append(item.detail);
            text.append('\n');
        }
        return text.toString();
    }

    /** Writes the report where the ignition log already goes. Returns null if it worked, else the reason. */
    static String saveReport(Context context) {
        try {
            REPORT.getParentFile().mkdirs();
            PrintWriter out = new PrintWriter(new FileWriter(REPORT));
            try {
                out.print(report(context));
            } finally {
                out.close();
            }
            return null;
        } catch (IOException error) {
            Log.w(TAG, "Could not save the report", error);
            return "Could not save the report";
        }
    }

    // ---- small helpers ----

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static String read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        byte[] buffer = new byte[256];
        for (int count; text.size() < limit && (count = in.read(buffer)) > 0; ) text.write(buffer, 0, count);
        return text.toString("UTF-8");
    }

    private static int intAt(byte[] bytes, int at) {
        return (bytes[at] & 0xff) | (bytes[at + 1] & 0xff) << 8 | (bytes[at + 2] & 0xff) << 16
                | (bytes[at + 3] & 0xff) << 24;
    }
}
