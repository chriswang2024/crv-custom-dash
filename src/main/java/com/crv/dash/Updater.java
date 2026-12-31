package com.crv.dash;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.UnknownHostException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/**
 * Updates the app from the project's GitHub releases. The download has to match its published checksum and be
 * signed with this app's key. A root script then installs it and reopens the app, because Android ends the app
 * while it is being replaced.
 *
 * An automatic update (see CardService) differs in one way: afterwards it restarts only the background service,
 * where a manual one reopens the settings screen, which would pop up over CarPlay as the car starts.
 */
final class Updater {
    private static final String TAG = "CrvUpdate";
    private static final String RELEASES = "https://github.com/chriswang2024/crv-custom-dash/releases/";
    private static final long INSTALL_MS = 3 * 60 * 1000;

    // Shared by every opening of the settings screen. The work carries on if the screen closes.
    private static volatile String message = "";
    private static volatile boolean running;
    private static volatile long installStarted;

    /** Told when an update run ends. Called on the updater's thread. */
    interface Done {
        /** @param reachedGitHub whether the release details were read, as opposed to no network or a timeout */
        void finished(boolean reachedGitHub);
    }

    private Updater() {
    }

    static void start(Context context) {
        start(context, false, null);
    }

    /** Returns false, and does nothing, if an update is already under way. */
    static synchronized boolean start(Context context, boolean automatic, Done done) {
        return start(context, automatic, null, done);
    }

    static synchronized boolean switchTo(Context context, UpdateChannel target) {
        return start(context, false, target, null);
    }

    private static boolean start(Context context, boolean automatic, UpdateChannel target, Done done) {
        // An automatic install that failed leaves its result behind. Collect it here too, since the settings
        // screen may not have been open to do so, or no later update could start.
        if (installStarted != 0) status(context);
        if (isBusy()) return false;
        running = true;
        installStarted = 0;
        message = "Checking GitHub…";
        Context app = context.getApplicationContext();
        new Thread(() -> {
            boolean[] reached = new boolean[1];
            try {
                update(app, automatic, target, reached);
            } catch (UnknownHostException error) {
                fail("no internet connection");
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Update failed", error);
                fail(error.getMessage() == null ? error.toString() : error.getMessage());
            } finally {
                running = false;
                if (done != null) done.finished(reached[0]);
            }
        }, "updater").start();
        return true;
    }

    static boolean isBusy() {
        return running || installStarted != 0;
    }

    /** The line for the settings screen. Also collects the result that the install script leaves behind. */
    static String status(Context context) {
        File result = new File(folder(context), "result.txt");
        if (!running && result.isFile()) {
            String text = read(result).trim();
            result.delete();
            installStarted = 0;
            if (text.contains("Success")) message = "Updated to version " + installed(context).versionName + ".";
            else fail("Android refused it (" + text.replace('\n', ' ') + ")");
        } else if (installStarted != 0 && SystemClock.elapsedRealtime() - installStarted > INSTALL_MS) {
            installStarted = 0;
            fail("the installer did not answer");
        }
        return message.isEmpty() ? "Version " + installed(context).versionName + "." : message;
    }

    private static void fail(String reason) {
        message = "Update failed: " + reason + ". The app was not changed.";
    }

    private static void update(Context context, boolean automatic, UpdateChannel target, boolean[] reached)
            throws IOException {
        File folder = folder(context);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("no space for the download");
        PackageInfo current = installed(context);
        UpdateChannel installed = UpdateChannel.installed(current.versionName);
        boolean switching = target != null && target != installed;
        UpdateChannel channel = switching ? target : installed;
        SecureConnection web = connect(context);
        UpdateInfo latest = latest(web, channel);
        reached[0] = true;
        if (!channel.shouldInstall(latest, current.versionCode, installed, switching)) {
            message = "Version " + current.versionName + " is the latest.";
            return;
        }

        File apk = new File(folder, "update.apk");
        // The release is named by its version, so the APK cannot come from a newer one than its description.
        download(web.open(RELEASES + "download/" + channel.releasePrefix + latest.version + "/custom-dash.apk"),
                latest, apk);
        check(context, apk, latest);
        keepFont(context);

        message = "Installing version " + latest.name + ". The app will close and reopen.";
        File script = new File(folder, "install.sh");
        copy(context.getAssets().open("update/install.sh"), script);
        new File(folder, "result.txt").delete();
        installStarted = SystemClock.elapsedRealtime();
        try {
            // In a session of its own, like WifiTest, so that it outlives this app.
            String mode = automatic ? " auto" : " manual";
            String downgrade = switching && latest.version < current.versionCode ? " downgrade" : "";
            new ProcessBuilder("/system/xbin/su", "-c", "/system/xbin/busybox setsid /system/bin/sh "
                    + script.getAbsolutePath() + " " + folder.getAbsolutePath() + mode + downgrade
                    + " </dev/null >/dev/null 2>&1 &")
                    .start();
        } catch (IOException error) {
            installStarted = 0;
            throw new IOException("no root access");
        }
    }

    static SecureConnection connect(Context context) throws IOException {
        try (InputStream roots = context.getAssets().open("update/roots.pem")) {
            return new SecureConnection(roots);
        }
    }

    /** The newest release's description. Throws if GitHub cannot be reached or the description is unusable. */
    static UpdateInfo latest(SecureConnection web, UpdateChannel channel) throws IOException {
        UpdateInfo latest = UpdateInfo.parse(text(web.open(RELEASES + channel.manifestPath)));
        if (latest == null || latest.channel != channel) throw new IOException("the " + channel.id
                + " release details are invalid");
        return latest;
    }

    static int installedVersion(Context context) {
        return installed(context).versionCode;
    }

    static String installedName(Context context) {
        return installed(context).versionName;
    }

    private static void download(HttpURLConnection connection, UpdateInfo latest, File apk) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("SHA-256 unavailable");
        }
        int total = 0;
        try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
            byte[] buffer = new byte[16 * 1024];
            for (int count; (count = in.read(buffer)) > 0; ) {
                total += count;
                if (total > latest.size) break;
                digest.update(buffer, 0, count);
                out.write(buffer, 0, count);
                message = "Downloading version " + latest.name + ": " + 100L * total / latest.size + "%";
            }
        } finally {
            connection.disconnect();
        }
        StringBuilder sum = new StringBuilder();
        for (byte value : digest.digest()) sum.append(String.format("%02x", value));
        if (total != latest.size || !latest.sha256.contentEquals(sum)) {
            apk.delete();
            throw new IOException("the download was incomplete or damaged");
        }
    }

    /** Android makes the same checks while installing. Made here first, they give a clearer message. */
    private static void check(Context context, File apk, UpdateInfo latest) throws IOException {
        PackageManager packages = context.getPackageManager();
        PackageInfo update = packages.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNATURES);
        String problem = null;
        if (update == null || !context.getPackageName().equals(update.packageName)
                || update.versionCode != latest.version || !latest.name.equals(update.versionName)) {
            problem = "the download is not this app";
        } else {
            try {
                PackageInfo current = packages.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
                if (!Arrays.equals(current.signatures, update.signatures)) problem = "it is signed with a different key";
            } catch (PackageManager.NameNotFoundException impossible) {
                problem = "this app could not be checked";
            }
        }
        if (problem != null) {
            apk.delete();
            throw new IOException(problem);
        }
    }

    /** Public releases leave out the personal font, so one that came with this build is kept for later ones. */
    private static void keepFont(Context context) throws IOException {
        InputStream font;
        try {
            font = context.getAssets().open(ClusterView.PERSONAL_FONT_ASSET);
        } catch (FileNotFoundException none) {
            return;
        }
        File kept = ClusterView.keptFont(context);
        File part = new File(kept.getPath() + ".part");
        copy(font, part);
        if (!part.renameTo(kept)) throw new IOException("the card's font could not be kept");
    }

    private static PackageInfo installed(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static File folder(Context context) {
        return new File(context.getFilesDir(), "update");
    }

    private static String text(HttpURLConnection connection) throws IOException {
        try (InputStream in = connection.getInputStream()) {
            return readAll(in, 4096);
        } finally {
            connection.disconnect();
        }
    }

    private static String read(File file) {
        try (InputStream in = new FileInputStream(file)) {
            return readAll(in, 1024);
        } catch (IOException error) {
            return error.toString();
        }
    }

    private static String readAll(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        for (int count; text.size() < limit && (count = in.read(buffer)) > 0; ) text.write(buffer, 0, count);
        return text.toString("UTF-8");
    }

    private static void copy(InputStream from, File to) throws IOException {
        try (InputStream in = from; OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[16 * 1024];
            for (int count; (count = in.read(buffer)) > 0; ) out.write(buffer, 0, count);
        }
    }
}
