package com.crv.dash;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;

/**
 * Replaces the factory climate and volume bar on the head unit's own screen with small bubbles at the bottom, so
 * that CarPlay's turn directions are visible.
 *
 * It takes over while CarPlay is in front and the ignition is on. It also holds the bar back for ClimateScreen.
 * On other screens, or if suppression fails, the factory bar resumes. Main thread only.
 */
final class HeadUnitBubbles implements HeaderListener.Listener {
    private static final String TAG = "CrvBubbles";

    /** Lets the turn-direction reader sit out the moments when a bubble covers part of CarPlay. */
    interface Pause {
        void hold(long milliseconds);
    }

    private final Context context;
    private final Pause pause;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HeaderListener listener;
    private final BarBan ban;
    private final WindowManager windows;
    private BubbleView view;
    private boolean attached, suppressing, wanted, climateCovered;

    HeadUnitBubbles(Context context, Pause pause) {
        this.context = context.getApplicationContext();
        this.pause = pause;
        listener = new HeaderListener(context, this);
        ban = new BarBan(context);
        windows = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    /** Undoes what an earlier run may have left behind. Call once when the service starts. */
    void recover() {
        ban.recover();
    }

    /** Called every second. `shouldRun` is the setting combined with the ignition being on. */
    void update(boolean shouldRun) {
        wanted = shouldRun;
        if (wanted) listener.start();
        else listener.stop();
        refresh();
    }

    /** While Dashi's climate screen is up it shows these changes itself, so the factory bar stays away there too. */
    void climate(boolean covered) {
        climateCovered = covered;
        refresh();
    }

    private void refresh() {
        if (climateCovered) {
            suppressing = false;
            detach();
            ban.hold(SystemClock.elapsedRealtime());
        } else if (wanted && NavReader.carPlayInFront(context)) {
            suppressing = true;
            ban.hold(SystemClock.elapsedRealtime());
        } else {
            giveBack();
        }
    }

    void stop() {
        wanted = climateCovered = false;
        listener.stop();
        giveBack();
    }

    String diagnostic() {
        return "bubbleListener=" + wanted + " factoryBarHeld=" + ban.isActive()
                + " bubbleWindow=" + attached + " climateOverlay=" + climateCovered;
    }

    private void giveBack() {
        suppressing = false;
        detach();
        ban.release();
    }

    @Override public void onTemps(String passenger, String driver, boolean passengerChanged, boolean driverChanged) {
        BubbleView bubbles = bubbles();
        if (bubbles == null) return;
        if (driverChanged) bubbles.showTemperature(false, driver);
        if (passengerChanged) bubbles.showTemperature(true, passenger);
        pause.hold(BubbleView.LIFETIME_MS);
    }

    @Override public void onFan(int level) {
        BubbleView bubbles = bubbles();
        if (bubbles == null) return;
        bubbles.showFan(level);
        pause.hold(BubbleView.LIFETIME_MS);
    }

    @Override public void onVolume(int level) {
        BubbleView bubbles = bubbles();
        if (bubbles == null) return;
        bubbles.showVolume(level);
        pause.hold(BubbleView.LIFETIME_MS);
    }

    /** The view to draw in, or null when the factory bar is the one showing. */
    private BubbleView bubbles() {
        if (!suppressing || !ban.isActive()) return null;
        if (view == null) {
            view = new BubbleView(context, ClusterView.typeface(context));
            view.setIdleListener(() -> main.post(this::detach));
        }
        if (!attached) {
            // Over CarPlay, never taking a touch or the focus from it.
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, BubbleView.STRIP_HEIGHT,
                    WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.BOTTOM | Gravity.LEFT;
            try {
                windows.addView(view, params);
                attached = true;
            } catch (RuntimeException error) {
                Log.w(TAG, "Could not open the bubble window", error);
                return null;
            }
        }
        return view;
    }

    private void detach() {
        if (!attached || view == null) return;
        // A bubble that arrived while this was queued keeps the window.
        if (suppressing && !view.isIdle()) return;
        attached = false;
        view.clear();
        try {
            windows.removeView(view);
        } catch (RuntimeException alreadyGone) {
            Log.w(TAG, "The bubble window was already gone", alreadyGone);
        }
    }
}
