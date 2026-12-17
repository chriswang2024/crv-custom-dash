package com.crv.dash;

import android.util.Log;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.FileReader;
import java.io.IOException;

/**
 * Reports where the head unit's touchscreen is pressed, without taking the press from anyone. Android hides the
 * position of a press that belongs to another app, so this reads the touchscreen device itself, as root. The device
 * reports in screen pixels. Nothing is stored.
 */
final class TouchReader {
    interface Listener {
        /** Called on the reading thread. */
        void onDown(int x, int y);
    }

    private static final String TAG = "CrvTouch";
    private static final String SU = "/system/xbin/su";
    private static final String DEVICE_NAME = "uinput4lvds";

    private final Listener listener;
    private Process process;
    private boolean running;

    TouchReader(Listener listener) {
        this.listener = listener;
    }

    synchronized void start() {
        if (running) return;
        running = true;
        new Thread(this::follow, "touch-reader").start();
    }

    synchronized void stop() {
        running = false;
        // The root side ends by itself at the next press, when it finds nobody reading.
        if (process != null) process.destroy();
        process = null;
    }

    private void follow() {
        Process mine = null;
        try {
            String device = device();
            if (device == null) throw new IOException("No touchscreen device");
            synchronized (this) {
                if (!running) return;
                mine = process = new ProcessBuilder(SU, "-c", "exec cat " + device).start();
            }
            DataInputStream events = new DataInputStream(mine.getInputStream());
            byte[] event = new byte[16]; // time (8), type (2), code (2), value (4), little endian
            TouchPresses presses = new TouchPresses();
            while (true) {
                events.readFully(event);
                int type = (event[8] & 0xff) | (event[9] & 0xff) << 8;
                int code = (event[10] & 0xff) | (event[11] & 0xff) << 8;
                int value = (event[12] & 0xff) | (event[13] & 0xff) << 8 | (event[14] & 0xff) << 16 | event[15] << 24;
                if (presses.add(type, code, value)) listener.onDown(presses.x, presses.y);
            }
        } catch (IOException ended) {
            synchronized (this) {
                // Without this the climate screen still follows the factory one, only a little later.
                if (running && mine == process) Log.w(TAG, "Touches cannot be read", ended);
            }
        } finally {
            if (mine != null) mine.destroy();
        }
    }

    private static String device() throws IOException {
        BufferedReader lines = new BufferedReader(new FileReader("/proc/bus/input/devices"));
        try {
            boolean found = false;
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.startsWith("N:")) found = line.contains('"' + DEVICE_NAME + '"');
                if (!found || !line.startsWith("H:")) continue;
                for (String word : line.split("[ =]")) if (word.matches("event[0-9]+")) return "/dev/input/" + word;
            }
            return null;
        } finally {
            lines.close();
        }
    }
}
