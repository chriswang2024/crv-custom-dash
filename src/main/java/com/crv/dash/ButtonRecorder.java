package com.crv.dash;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * Follows the head unit's log as root for steering wheel volume, skip and Enter events.
 * {@link LogRecorder} keeps the diagnostic history.
 *
 * A skip that works leaves three kinds of line: the wheel switch (StrgSwApService), the button handed to
 * the CarPlay stack (inputButtonEvent) and "Forwarding ... button to iAP2 driver".
 */
final class ButtonRecorder {
    interface VolumeListener { void onVolume(int level); }
    interface SkipListener { void onSkip(int action); }
    private final VolumeListener volume;
    private final SkipListener skip;
    private final Runnable enter;
    private volatile boolean listening;

    boolean isListening() {
        return running && listening;
    }

    ButtonRecorder(VolumeListener volume, SkipListener skip, Runnable enter) {
        this.volume = volume;
        this.skip = skip;
        this.enter = enter;
    }

    private static final String SU = "/system/xbin/su";
    private static final long RETRY_MS = 30_000;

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

    private void follow() {
        while (running) {
            try {
                read();
            } catch (IOException error) {
                android.util.Log.w("CrvFeed", "button reader failed: " + error.getMessage());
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
                "logcat -v time -s StrgSwApService:I AvApService:I ExternalDisplayOutService:I CrvFeed:I").start();
        synchronized (this) {
            process = started;
            if (!running) started.destroy();
        }
        try {
            android.util.Log.i("CrvFeed", marker);
            BufferedReader lines = new BufferedReader(new InputStreamReader(started.getInputStream(), "UTF-8"));
            EnterButton enterButton = new EnterButton();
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
                if (enterButton.pressed(line)) {
                    enter.run();
                    continue;
                }
                int action = SkipFeedback.parse(line);
                if (action != SkipFeedback.NONE && StartupControl.feedbackActive()) skip.onSkip(action);
            }
        } finally {
            listening = false;
            started.destroy();
        }
    }
}
