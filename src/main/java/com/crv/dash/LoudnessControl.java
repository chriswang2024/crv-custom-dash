package com.crv.dash;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Keeps the receiver in stock bypass unless a current factory media volume and preset are available. */
final class LoudnessControl {
    static final int LOW = 1, MED = 2, HIGH = 3, EXTRA_HIGH = 4;
    private static final String TAG = "CrvLoudness";
    private static final String[] ASSETS = {"setup.sh", "launcher", "libcrv_loudness.so"};
    private static final Executor SETUP = Executors.newSingleThreadExecutor();
    private static volatile String status = "off";
    private static volatile boolean ownsOrStarting;
    private final ExecutorService volumeReader = Executors.newSingleThreadExecutor();
    private final Context context;
    private final Handler main;
    private final SongReader songs;
    private final File control;
    private final File assets;
    private final Runnable readVolume = this::sample;
    private boolean unpacked, applying, reading, closed, needsCleanup, paused;
    private int preset = -1, lastVolume = -1, generation, writtenPreset, writtenVolume;
    private long nextSetup, renewControl;

    LoudnessControl(Context context, Handler main, SongReader songs) {
        this.context = context.getApplicationContext();
        this.main = main;
        this.songs = songs;
        control = new File(context.getFilesDir(), "loudness.control");
        assets = new File(context.getFilesDir(), "loudness");
        needsCleanup = assets.isDirectory();
    }

    static boolean supported() {
        return "vcm30t30".equals(Build.DEVICE) && "1.F1A7.11".equals(Build.DISPLAY);
    }

    static boolean blocksWireless() { return ownsOrStarting; }

    static String status() { return status; }

    void update(int requested, boolean powered) {
        if (closed || !supported()) return;
        // Honda restarts jmcs at key-off. Keep the launcher mounted so the
        // first USB handshake on wake doesn't race a second receiver restart.
        paused = requested != 0 && !powered;
        if (paused) requested = 0;
        if (preset != requested) {
            generation++;
            preset = requested;
            nextSetup = 0;
            main.removeCallbacks(readVolume);
            publish();
            if (preset != 0) main.post(readVolume);
        }
        if (paused) return;
        long now = SystemClock.elapsedRealtime();
        if (applying || now < nextSetup) return;
        if (preset != 0) {
            if ("unsupported".equals(status) || "error".equals(status)) return;
            nextSetup = now + ("ready".equals(status) ? 15_000 : 2_500);
            sync(true);
        } else if (needsCleanup || ownsOrStarting || !"off".equals(status)) {
            nextSetup = now + 2_500;
            sync(false);
        }
    }

    private void sample() {
        if (closed || preset == 0 || reading) return;
        reading = true;
        int request = generation;
        volumeReader.execute(() -> {
            int volume = songs.mediaVolume();
            main.post(() -> {
                reading = false;
                if (closed || preset == 0) return;
                if (generation == request) {
                    lastVolume = volume;
                    publish();
                }
                main.postDelayed(readVolume, generation == request ? 250 : 0);
            });
        });
    }

    private void publish() {
        if (preset == 0) {
            lastVolume = -1;
            writtenPreset = 0;
            if (control.exists() && !control.delete()) Log.w(TAG, "Could not clear loudness control");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (writtenPreset == preset && writtenVolume == lastVolume) {
            if (now < renewControl) return;
            if (control.setLastModified(System.currentTimeMillis())) {
                renewControl = now + 1500;
                return;
            }
        }
        File pending = new File(control.getPath() + ".next");
        try {
            // Replacing the file atomically lets the receiver treat malformed or expired state as stock.
            try (FileOutputStream out = new FileOutputStream(pending)) {
                out.write((preset + " " + lastVolume + "\n").getBytes("US-ASCII"));
            }
            if (!pending.renameTo(control)) throw new IOException("Could not publish loudness control");
            writtenPreset = preset;
            writtenVolume = lastVolume;
            renewControl = now + 1500;
        } catch (IOException error) {
            pending.delete();
            Log.w(TAG, "Loudness control unavailable", error);
        }
    }

    private void sync(boolean enable) {
        applying = true;
        if (enable && !"ready".equals(status)) status = "starting";
        ownsOrStarting = true;
        SETUP.execute(() -> {
            String result = setup(enable);
            main.post(() -> {
                applying = false;
                status = result;
                if (!enable) {
                    needsCleanup = !"off".equals(result);
                    ownsOrStarting = needsCleanup;
                }
                else if ("busy".equals(result) || "unsupported".equals(result)) ownsOrStarting = false;
                if (paused && !closed) return;
                if ((!enable && preset != 0 && !closed) || (enable && (preset == 0 || closed))) {
                    nextSetup = 0;
                    if (closed) sync(false);
                    else update(preset, true);
                }
            });
        });
    }

    private String setup(boolean enable) {
        Process process = null;
        try {
            if (!unpacked) {
                if (!assets.isDirectory() && !assets.mkdirs()) throw new IOException("No asset directory");
                for (String name : ASSETS) {
                    try (InputStream from = context.getAssets().open("loudness/" + name);
                            FileOutputStream to = new FileOutputStream(new File(assets, name))) {
                        byte[] buffer = new byte[4096];
                        for (int size; (size = from.read(buffer)) != -1; ) to.write(buffer, 0, size);
                    }
                }
                unpacked = true;
            }
            process = new ProcessBuilder("/system/xbin/su", "-c",
                    "/system/xbin/busybox timeout -t 40 /system/bin/sh "
                    + assets + "/setup.sh " + (enable ? "enable" : "disable"))
                    .redirectErrorStream(true).start();
            String result = "error";
            try (BufferedReader output = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"))) {
                for (String line; (line = output.readLine()) != null; ) {
                    switch (line.trim()) {
                        case "off": case "ready": case "unplug": case "busy": case "unsupported":
                            result = line.trim();
                            break;
                        default:
                            Log.i(TAG, line);
                    }
                }
            }
            return process.waitFor() == 0 ? result : "error";
        } catch (IOException error) {
            Log.w(TAG, "Could not set up the receiver", error);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            if (process != null) process.destroy();
        }
        return "error";
    }

    void close() {
        if (!supported()) return;
        closed = true;
        preset = 0;
        main.removeCallbacks(readVolume);
        volumeReader.shutdown();
        publish();
        if (!applying && ownsOrStarting) sync(false);
    }
}
