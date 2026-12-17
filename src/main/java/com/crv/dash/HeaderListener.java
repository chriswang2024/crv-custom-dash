package com.crv.dash;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Listens for the changes the factory bar would show and reports them once each, saying which control moved.
 * It needs no root: the header broadcast can be read by any app.
 *
 * The broadcast carries values, not the control that was turned, so temperatures are compared with the last
 * ones seen. The factory also sends the new resting temperatures just before the change itself, so those are
 * only adopted as the baseline after a short wait, unless the change arrives first. Everything runs on the
 * main thread.
 */
final class HeaderListener {
    interface Listener {
        /** At least one of the two flags is true. */
        void onTemps(String passenger, String driver, boolean passengerChanged, boolean driverChanged);

        void onFan(int level);

        void onVolume(int level);
    }

    // The factory repeats each change two or three times within about 300 ms.
    private static final long DUPLICATE_MS = 600;
    private static final long ADOPT_MS = 800;

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean listening;
    private String knownPassenger, knownDriver, latestPassenger, latestDriver;
    private int lastFan = -1, lastVolume = -1;
    private long lastTempsAt, lastFanAt, lastVolumeAt;

    private final Runnable adopt = new Runnable() {
        @Override public void run() {
            knownPassenger = latestPassenger;
            knownDriver = latestDriver;
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context unused, Intent intent) {
            if (!HeaderEvent.ACTION.equals(intent.getAction())) return;
            HeaderEvent event = HeaderEvent.parse(intent.getIntArrayExtra(HeaderEvent.EXTRA_FUNCTION),
                    intent.getStringArrayExtra(HeaderEvent.EXTRA_PARTS));
            if (event != null) handle(event);
        }
    };

    /** The newest temperatures heard, or null before any. Both always come together. */
    String passenger() {
        return latestPassenger;
    }

    String driver() {
        return latestDriver;
    }

    HeaderListener(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    void start() {
        if (listening) return;
        listening = true;
        context.registerReceiver(receiver, new IntentFilter(HeaderEvent.ACTION));
    }

    void stop() {
        if (!listening) return;
        listening = false;
        try {
            context.unregisterReceiver(receiver);
        } catch (IllegalArgumentException alreadyGone) {
            // Nothing to undo.
        }
        main.removeCallbacksAndMessages(null);
        // What the temperatures were is unknown after a gap, so the next change reports both.
        knownPassenger = knownDriver = latestPassenger = latestDriver = null;
        lastFan = lastVolume = -1;
    }

    private void handle(HeaderEvent event) {
        long now = SystemClock.uptimeMillis();
        if (event.kind == HeaderEvent.FAN) {
            if (event.level == lastFan && now - lastFanAt < DUPLICATE_MS) return;
            lastFan = event.level;
            lastFanAt = now;
            listener.onFan(event.level);
        } else if (event.kind == HeaderEvent.VOLUME) {
            if (event.level == lastVolume && now - lastVolumeAt < DUPLICATE_MS) return;
            lastVolume = event.level;
            lastVolumeAt = now;
            listener.onVolume(event.level);
        } else {
            temperatures(event, now);
        }
    }

    private void temperatures(HeaderEvent event, long now) {
        if (!event.interrupt) {
            latestPassenger = event.passenger;
            latestDriver = event.driver;
            main.removeCallbacks(adopt);
            if (knownPassenger == null) adopt.run();
            else if (!latestPassenger.equals(knownPassenger) || !latestDriver.equals(knownDriver))
                main.postDelayed(adopt, ADOPT_MS);
            return;
        }
        main.removeCallbacks(adopt);
        boolean passengerChanged = !event.passenger.equals(knownPassenger);
        boolean driverChanged = !event.driver.equals(knownDriver);
        boolean repeat = !passengerChanged && !driverChanged && now - lastTempsAt < DUPLICATE_MS;
        knownPassenger = latestPassenger = event.passenger;
        knownDriver = latestDriver = event.driver;
        if (repeat) return;
        lastTempsAt = now;
        // Pressing at the end of the range changes nothing, so show both rather than nothing.
        if (!passengerChanged && !driverChanged) passengerChanged = driverChanged = true;
        listener.onTemps(event.passenger, event.driver, passengerChanged, driverChanged);
    }
}
