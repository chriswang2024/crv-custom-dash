package com.crv.dash;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** The app owns the desired state. The two on-unit supervisors own changes and recovery. */
final class StartupControl {
    private static final String TAG = "CrvStartup";
    private static final String ROOT = "/data/local/crv-wcp/";
    private static final File POPUP_ACTIVE = new File("/sdcard/crv-dash/popup.active");
    private static final File WIRELESS_STATUS = new File(ROOT + "wireless.status");
    private static final Executor POPUPS = Executors.newSingleThreadExecutor();
    private static final Executor WIRELESS = Executors.newSingleThreadExecutor();
    private final File popupLease;
    private final File wirelessLease;
    private boolean tryingWireless, supervisingPopup, checkedWireless;
    private long nextPopupTry, nextPopupTouch, nextWirelessTouch;
    private int attempts;

    StartupControl(Context context) {
        popupLease = new File(context.getFilesDir(), "popup.lease");
        wirelessLease = new File(context.getFilesDir(), "wireless.active");
    }

    static boolean hasWireless() { return new File(ROOT + "wireless.sh").isFile(); }
    static boolean hasFeedback() { return new File(ROOT + "popup_start.sh").isFile(); }

    static boolean feedbackActive() {
        long age = System.currentTimeMillis() - POPUP_ACTIVE.lastModified();
        return age >= 0 && age < 10000;
    }

    static String wirelessState() {
        try (BufferedReader in = new BufferedReader(new FileReader(WIRELESS_STATUS))) {
            String line = in.readLine();
            if (line != null) return line.trim();
        } catch (IOException ignored) {
            // No status yet on a fresh installation.
        }
        return "idle";
    }

    static boolean wirelessBusy() {
        String state = wirelessState();
        return "starting".equals(state) || "connected".equals(state) || "stopping".equals(state);
    }

    // The launchers are fixed, root-owned files. Never pass log, UI or phone data to su.
    private static void submit(Executor worker, String command) {
        worker.execute(() -> {
            Log.i(TAG, command);
            try {
                Process p = new ProcessBuilder("/system/xbin/su", "-c", "sh " + ROOT + command)
                        .redirectErrorStream(true).start();
                try (InputStream output = p.getInputStream()) {
                    byte[] buffer = new byte[256];
                    while (output.read(buffer) != -1) { /* supervisors keep their own logs */ }
                    int code = p.waitFor();
                    if (code != 0) Log.w(TAG, command + " exited " + code);
                } finally {
                    p.destroy();
                }
            } catch (IOException e) {
                Log.w(TAG, command + " unavailable", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static boolean touch(File file) {
        try {
            if (file.createNewFile() || file.setLastModified(System.currentTimeMillis())) return true;
        } catch (IOException e) {
            Log.w(TAG, "Cannot refresh " + file.getName(), e);
        }
        return false;
    }

    // Called once per tick, and immediately when preferences or ignition change.
    // The controller manages reconnects while Dashi keeps the lease current.
    void wireless(boolean requested) {
        if (!requested) {
            if (tryingWireless || !checkedWireless || wirelessLease.exists()) {
                wirelessLease.delete();
                if (hasWireless()) submit(WIRELESS, "wireless.sh stop");
            }
            tryingWireless = false;
            checkedWireless = true;
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (tryingWireless && now < nextWirelessTouch) return;
        if (!hasWireless() || !touch(wirelessLease)) return;
        nextWirelessTouch = now + 4000;
        if (!tryingWireless) {
            tryingWireless = true;
            submit(WIRELESS, "wireless.sh start");
        }
    }

    /** Each ignition gets its own tries, so earlier failures do not leave feedback off for good. */
    void ignitionOn() {
        attempts = 0;
    }

    // Stay attached across page changes. The bridge checks the page at the actual button event.
    void feedback(boolean enabled, boolean ready, boolean clear) {
        if (!enabled || !ready) {
            if (supervisingPopup || popupLease.exists()) {
                popupLease.delete();
                if (!enabled && hasFeedback()) submit(POPUPS, "popup_stop.sh");
            }
            supervisingPopup = false;
            if (!enabled) attempts = 0;
            nextPopupTouch = nextPopupTry = 0;
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now < nextPopupTouch || !hasFeedback()) return;
        if (!touch(popupLease)) return;
        nextPopupTouch = now + 2000;
        supervisingPopup = true;
        if (feedbackActive()) {
            attempts = 0;
            nextPopupTry = 0;
        } else if (clear && attempts < 3 && now >= nextPopupTry) {
            attempts++;
            nextPopupTry = now + 45000;
            submit(POPUPS, "popup_start.sh");
        }
    }
}
