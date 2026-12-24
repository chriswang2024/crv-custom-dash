package com.crv.dash;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/**
 * Puts the range reader on the head unit and takes it off again. The reader is a second app, packed inside this
 * one, that has to sit in /system/app: Honda gives the distance to empty only to system apps. It stays there
 * until it is uninstalled here, even if Dashi itself is removed first.
 */
final class RangeInstaller {
    private static final String TAG = "CrvRange";
    private static final String SU = "/system/xbin/su";
    private static final String PACKAGE = "com.crv.dash.rangebridge";
    private static final String VEHICLE_PERMISSION = "com.mitsubishielectric.ada.permission.VEHICLE_RW";
    private static final String VEHICLE_LIBRARY = "com.mitsubishielectric.ada.appservice.vehiclecoordination.lib";
    private static final String DEVICE = "vcm30t30";
    private static final long SCRIPT_MS = 90_000;
    private static final long REGISTER_MS = 30_000;

    // Shared by every opening of the settings screen. The work carries on if the screen closes.
    private static volatile String message = "";
    private static volatile boolean busy;

    private RangeInstaller() {
    }

    /** Whether a reader that will serve this build of Dashi is installed. */
    static boolean isInstalled(Context context) {
        return context.getPackageManager().checkSignatures(context.getPackageName(), PACKAGE)
                == PackageManager.SIGNATURE_MATCH;
    }

    static boolean isBusy() {
        return busy;
    }

    /** What happened last, or is happening now. Empty when there is nothing to say. */
    static String status() {
        return message;
    }

    static synchronized void install(Context context) {
        if (busy) return;
        busy = true;
        message = "Installing the range reader…";
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                String problem = installNow(app);
                message = problem == null ? "" : "Not installed. " + problem;
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Range reader install failed", error);
                message = "Not installed. " + error.getMessage();
            } finally {
                busy = false;
            }
        }, "range-install").start();
    }

    static synchronized void uninstall(Context context) {
        if (busy) return;
        busy = true;
        message = "Uninstalling the range reader…";
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                String output = root("sh " + unpack(app) + "/setup.sh uninstall");
                if (!output.contains("setup: ok")) message = "Not uninstalled. " + reason(output);
                else if (!waitForReader(app, false)) message = "Restart the head unit to finish uninstalling.";
                else message = "";
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Range reader uninstall failed", error);
                message = "Not uninstalled. " + error.getMessage();
            } finally {
                busy = false;
            }
        }, "range-uninstall").start();
    }

    /** Returns what went wrong, or null. */
    private static String installNow(Context context) throws IOException {
        PackageManager packages = context.getPackageManager();
        String[] libraries = packages.getSystemSharedLibraryNames();
        if (!DEVICE.equals(Build.DEVICE) || libraries == null
                || !Arrays.asList(libraries).contains(VEHICLE_LIBRARY)) {
            return "This head unit is not supported.";
        }
        File folder = unpack(context);
        File apk = new File(folder, "reader.apk");
        String output = root("sh " + folder + "/setup.sh install " + apk + " " + md5(apk));
        if (!output.contains("setup: ok")) return reason(output);
        // Android notices a new system app by itself, without a restart.
        if (!waitForReader(context, true)) return "Restart the head unit, then look here again.";
        if (packages.checkPermission(VEHICLE_PERMISSION, PACKAGE) != PackageManager.PERMISSION_GRANTED) {
            return "Honda's vehicle permission was not granted. Restart the head unit.";
        }
        return null;
    }

    /** Waits for Android to register the reader, or to forget it. */
    private static boolean waitForReader(Context context, boolean present) {
        long deadline = SystemClock.elapsedRealtime() + REGISTER_MS;
        while (true) {
            boolean found = true;
            try {
                context.getPackageManager().getPackageInfo(PACKAGE, 0);
            } catch (PackageManager.NameNotFoundException missing) {
                found = false;
            }
            if (present ? found && isInstalled(context) : !found) return true;
            if (SystemClock.elapsedRealtime() >= deadline) return false;
            SystemClock.sleep(500);
        }
    }

    /** Copies the reader and its script out of the app, where root can reach them. */
    private static File unpack(Context context) throws IOException {
        File folder = new File(context.getFilesDir(), "range");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("No space for the range reader.");
        for (String name : new String[] {"reader.apk", "setup.sh"}) {
            try (InputStream in = context.getAssets().open("range/" + name);
                    OutputStream out = new FileOutputStream(new File(folder, name))) {
                byte[] buffer = new byte[4096];
                for (int count; (count = in.read(buffer)) > 0; ) out.write(buffer, 0, count);
            }
        }
        return folder;
    }

    /** Runs a fixed command as root and returns what it printed. Never pass log, UI or phone data here. */
    private static String root(String command) throws IOException {
        final Process process;
        try {
            process = new ProcessBuilder(SU, "-c", command).redirectErrorStream(true).start();
        } catch (IOException error) {
            throw new IOException("No root access. Run the setup check.");
        }
        // End it rather than wait forever for an approval that never comes.
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(SCRIPT_MS);
                process.destroy();
            } catch (InterruptedException finished) {
                // The command ended in time.
            }
        }, "range-su-timeout");
        watchdog.start();
        try (InputStream in = process.getInputStream()) {
            process.getOutputStream().close();
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            for (int count; (count = in.read(buffer)) > 0; ) text.write(buffer, 0, count);
            return text.toString("UTF-8");
        } finally {
            watchdog.interrupt();
            process.destroy();
        }
    }

    /** The script's own explanation, which comes before its "setup: failed" line. */
    private static String reason(String output) {
        String text = output.replace("setup: failed", "").trim();
        if (text.isEmpty()) return "No root access. Run the setup check.";
        return text.substring(text.lastIndexOf('\n') + 1);
    }

    private static String md5(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("MD5 unavailable");
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[4096];
            for (int count; (count = in.read(buffer)) > 0; ) digest.update(buffer, 0, count);
        }
        StringBuilder sum = new StringBuilder();
        for (byte value : digest.digest()) sum.append(String.format("%02x", value));
        return sum.toString();
    }
}
