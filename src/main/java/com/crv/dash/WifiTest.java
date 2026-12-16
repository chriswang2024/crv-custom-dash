package com.crv.dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Starts the access point test (assets/tests/ap_test.sh) as a root process of its own, so that it finishes and
 * restores Wi-Fi even if this app is closed, and reports how it is going. Results go to
 * /sdcard/crv-dash/tests/.
 */
final class WifiTest {
    static final String SSID = "CRV-Test";
    private static final String SU = "/system/xbin/su";
    private static final String PREFERENCES = "wifi_test";
    private static final String MARKER = "wifi_test_running";
    // Longer than the script can take; after this an unfinished test counts as abandoned.
    private static final long ABANDONED_MS = 6 * 60 * 1000;

    private WifiTest() {
    }

    /** The test network's password: random, made once and kept, so the phone can remember the network. */
    static String password(Context context) {
        SharedPreferences preferences = preferences(context);
        String password = preferences.getString("password", null);
        if (password == null) {
            // No letters or digits that look alike. Anyone on this network could reach the unit's open ADB.
            String alphabet = "abcdefghjkmnpqrstuvwxyz23456789";
            SecureRandom random = new SecureRandom();
            StringBuilder made = new StringBuilder();
            for (int i = 0; i < 12; i++) made.append(alphabet.charAt(random.nextInt(alphabet.length())));
            password = made.toString();
            preferences.edit().putString("password", password).commit();
        }
        return password;
    }

    static boolean isRunning(Context context) {
        File marker = new File(context.getFilesDir(), MARKER);
        return marker.exists() && !isAbandoned(marker);
    }

    static void start(Context context) throws IOException {
        File app = context.getFilesDir();
        File output = new File("/sdcard/crv-dash/tests/"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()));
        if (!output.isDirectory() && !output.mkdirs()) throw new IOException("Cannot create " + output);

        File script = new File(app, "ap_test.sh");
        InputStream asset = context.getAssets().open("tests/ap_test.sh");
        try {
            OutputStream copy = new FileOutputStream(script);
            try {
                byte[] buffer = new byte[4096];
                for (int read; (read = asset.read(buffer)) > 0; ) copy.write(buffer, 0, read);
            } finally {
                copy.close();
            }
        } finally {
            asset.close();
        }

        String network = "interface=wlan0\ndriver=nl80211\nssid=" + SSID + "\ncountry_code=US\n"
                + "ieee80211n=1\nwmm_enabled=1\nauth_algs=1\nwpa=2\nwpa_key_mgmt=WPA-PSK\nrsn_pairwise=CCMP\n"
                + "wpa_passphrase=" + password(context) + "\n";
        write(new File(app, "hostapd_5.conf"), network + "hw_mode=a\nchannel=149\n");
        write(new File(app, "hostapd_24.conf"), network + "hw_mode=g\nchannel=6\n");
        // No router option: the phone keeps using mobile data for the internet.
        write(new File(app, "udhcpd.conf"), "start 192.168.43.10\nend 192.168.43.50\ninterface wlan0\n"
                + "lease_file " + new File(app, "udhcpd.leases").getAbsolutePath() + "\n"
                + "pidfile " + new File(app, "udhcpd.pid").getAbsolutePath() + "\n"
                + "option subnet 255.255.255.0\noption lease 600\n");

        write(new File(app, MARKER), Long.toString(SystemClock.elapsedRealtime()));
        preferences(context).edit().putString("output", output.getAbsolutePath()).commit();
        run("/system/xbin/busybox setsid /system/bin/sh " + script.getAbsolutePath() + " " + output.getAbsolutePath()
                + " " + app.getAbsolutePath() + " </dev/null >/dev/null 2>&1 &");
    }

    /** The latest line of progress from the newest test, or an empty string if none has run. */
    static String status(Context context) {
        String output = preferences(context).getString("output", null);
        if (output == null) return "";
        String line = readLine(new File(output, "status.txt"));
        return line == null ? "" : line;
    }

    /**
     * Turns Wi-Fi back on if a test never finished, for example because the unit lost power during it. Called
     * when the card service starts.
     */
    static void restoreIfAbandoned(Context context) {
        File marker = new File(context.getFilesDir(), MARKER);
        if (!marker.exists() || !isAbandoned(marker)) return;
        IgnitionReader.append(System.currentTimeMillis() + " unfinished Wi-Fi test: turning Wi-Fi on");
        try {
            run("svc wifi enable");
            marker.delete();
        } catch (IOException error) {
            IgnitionReader.append(System.currentTimeMillis() + " could not turn Wi-Fi on: " + error);
        }
    }

    /** True once the test is too old to still be running, or was started before the unit restarted. */
    private static boolean isAbandoned(File marker) {
        String line = readLine(marker);
        long started;
        try {
            started = Long.parseLong(line == null ? "" : line.trim());
        } catch (NumberFormatException broken) {
            return true;
        }
        long age = SystemClock.elapsedRealtime() - started;
        return age < 0 || age > ABANDONED_MS;
    }

    /** Runs a command as root without waiting for it. */
    private static void run(String command) throws IOException {
        final Process process = new ProcessBuilder(SU, "-c", command).start();
        new Thread(() -> {
            try {
                process.waitFor();
            } catch (InterruptedException ignored) {
                // Nothing depends on the result.
            } finally {
                process.destroy();
            }
        }, "wifi-test-su").start();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private static void write(File file, String text) throws IOException {
        OutputStream stream = new FileOutputStream(file);
        try {
            stream.write(text.getBytes("UTF-8"));
        } finally {
            stream.close();
        }
    }

    private static String readLine(File file) {
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            try {
                return reader.readLine();
            } finally {
                reader.close();
            }
        } catch (IOException missing) {
            return null;
        }
    }
}
