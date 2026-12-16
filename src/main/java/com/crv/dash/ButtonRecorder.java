package com.crv.dash;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Keeps a record of steering wheel presses and whether they reached CarPlay, so that a drive on which skip
 * stopped working can be checked afterwards. It follows the head unit's own log as root and keeps only the
 * lines about wheel switches, buttons sent to CarPlay and the CarPlay driver. No song titles are kept.
 *
 * A skip that works leaves three kinds of line: the wheel switch (StrgSwApService), the button handed to
 * the CarPlay stack (inputButtonEvent) and "Forwarding ... button to iAP2 driver".
 */
final class ButtonRecorder {
    interface VolumeListener { void onVolume(int level); }
    interface SkipListener { void onSkip(int action); }
    private final VolumeListener volume;
    private final SkipListener skip;
    private volatile boolean listening;

    boolean isListening() {
        return running && listening;
    }

    ButtonRecorder(VolumeListener volume, SkipListener skip) {
        this.volume = volume;
        this.skip = skip;
    }

    private static final String SU = "/system/xbin/su";
    private static final File FILE = new File("/sdcard/crv-dash/buttons.log");
    private static final File OLD_FILE = new File("/sdcard/crv-dash/buttons.old.log");
    private static final long MAX_BYTES = 1024 * 1024;
    private static final long RETRY_MS = 30_000;
    private static final String[] WANTED = {
        "sendNoPriorityStrgKeyEvent", "inputButtonEvent", "DMEDIA_DRV_CARPLAY"
    };

    private volatile boolean running;
    private Thread thread;
    private Process process;

    synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::follow, "button-recorder");
        thread.start();
    }

    synchronized void stop() {
        running = false;
        listening = false;
        if (process != null) process.destroy();
        if (thread != null) thread.interrupt();
    }

    /** Adds a marker saying that a button press just did nothing. */
    static void markFailure() {
        append("=== " + now() + " REPORTED: a wheel button did nothing");
    }

    private void follow() {
        while (running) {
            append("=== " + now() + " recording started");
            try {
                read();
            } catch (IOException error) {
                append("=== " + now() + " recording failed: " + error.getMessage());
            }
            try {
                Thread.sleep(RETRY_MS);
            } catch (InterruptedException stopped) {
                return;
            }
        }
    }

    private void read() throws IOException {
        // Android 4.2 replays queued messages on connect. Ignore them until we see our own marker.
        String marker = "reader-ready-" + System.nanoTime();
        Process started = new ProcessBuilder(SU, "-c",
                "logcat -v time -s StrgSwApService:I AvApService:I MCS:V ExternalDisplayOutService:I CrvFeed:I").start();
        synchronized (this) {
            process = started;
            if (!running) started.destroy();
        }
        try {
            android.util.Log.i("CrvFeed", marker);
            BufferedReader lines = new BufferedReader(new InputStreamReader(started.getInputStream(), "UTF-8"));
            String line;
            while (running && (line = lines.readLine()) != null) {
                if (!listening) {
                    if (line.contains(marker)) listening = true;
                    continue;
                }
                if (line.contains("ExternalDisplayOutService")) {
                    int level = VolumeFeedback.parse(line);
                    if (level >= 0 && StartupControl.feedbackActive()) volume.onVolume(level);
                    continue;
                }
                if (!wanted(line)) continue;
                int action = SkipFeedback.parse(line);
                if (action != SkipFeedback.NONE && StartupControl.feedbackActive()) skip.onSkip(action);
                append(line);
            }
        } finally {
            listening = false;
            started.destroy();
        }
    }

    private static boolean wanted(String line) {
        for (String part : WANTED) {
            if (line.contains(part)) return true;
        }
        return false;
    }

    private static String now() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    /** Writes one line, keeping the file and one older copy to a bounded size. */
    private static synchronized void append(String line) {
        File folder = FILE.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) return;
        if (FILE.length() > MAX_BYTES) {
            OLD_FILE.delete();
            FILE.renameTo(OLD_FILE);
        }
        try (FileWriter writer = new FileWriter(FILE, true)) {
            writer.write(line + "\n");
        } catch (IOException ignored) {
            // The record is a diagnostic aid; the card carries on without it.
        }
    }
}
