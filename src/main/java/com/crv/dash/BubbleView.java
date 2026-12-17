package com.crv.dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/**
 * Small glass capsules along the bottom of the head unit screen, one for each control that was just changed:
 * driver temperature at the left, passenger temperature at the right, and fan speed or volume in the middle.
 * They rise in with a little spring, hold for a moment and sink away, so that the factory bar no longer has to
 * cover the top of CarPlay.
 *
 * Drawn for an 800 x 480 screen at 160 dpi, where one unit is one pixel. Frames are only requested while
 * something is moving.
 */
final class BubbleView extends View {
    interface IdleListener {
        void onIdle();
    }

    /** The height of the strip the capsules sit in. */
    static final int STRIP_HEIGHT = 132;
    /** Long enough for a bubble to finish leaving after its last change. */
    static final long LIFETIME_MS = 3200;

    private static final int DRIVER = 0, CENTER = 1, PASSENGER = 2;
    private static final int TEMP = 1, FAN = 2, VOLUME = 3;

    private static final long ENTER_MS = 380, EXIT_MS = 260, HOLD_MS = 2400, SPIN_MS = 800;
    private static final float HEIGHT = 64, EDGE = 28, FLOOR = 24;
    static final float TEMP_COLD = 60, TEMP_MID = 72, TEMP_HOT = 86;
    private static final int FAN_STEPS = HeaderEvent.FAN_STEPS;
    private static final float DIAL_MINIMUM = 0.1f;

    // Dark glass, as in CarPlay Ultra's overlays: nearly opaque so the map shows faintly, a light hairline on the
    // edge, white text, and a quieter white for captions and empty tracks.
    private static final int GLASS = 0xeb1c1c1e;
    private static final int HAIRLINE = 0x33ffffff;
    private static final int TEXT = 0xffffffff;
    private static final int CAPTION = 0x99ebebf5;
    private static final int TRACK = 0x33ffffff;
    static final int COLD = 0xff64d2ff, NEUTRAL = 0xfff2f2f7, HOT = 0xffff9f0a;

    private final Slot[] slots = {new Slot(), new Slot(), new Slot()};
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF box = new RectF();
    private final Path speaker = new Path();
    private final Runnable wake = this::invalidate;
    private IdleListener idleListener;
    private boolean idleSent = true;
    private long lastFrame;

    BubbleView(Context context, Typeface face) {
        super(context);
        text.setTypeface(face);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        speaker.moveTo(-9, -4);
        speaker.lineTo(-4, -4);
        speaker.lineTo(2, -9);
        speaker.lineTo(2, 9);
        speaker.lineTo(-4, 4);
        speaker.lineTo(-9, 4);
        speaker.close();
    }

    void setIdleListener(IdleListener listener) {
        idleListener = listener;
    }

    /** Whether anything is showing or on its way out. */
    boolean isIdle() {
        for (Slot slot : slots) if (slot.on) return false;
        return true;
    }

    void showTemperature(boolean passenger, String value) {
        float degrees = HeaderEvent.degrees(value);
        float fraction;
        if (Float.isNaN(degrees)) fraction = "HI".equalsIgnoreCase(value) ? 1 : 0;
        else fraction = clamp((degrees - TEMP_COLD) / (TEMP_HOT - TEMP_COLD));
        // Even the coldest setting keeps a visible stretch of dial, so it never reads as empty.
        fraction = DIAL_MINIMUM + (1 - DIAL_MINIMUM) * fraction;
        int tint = Float.isNaN(degrees) ? ("HI".equalsIgnoreCase(value) ? HOT : COLD) : tint(degrees);
        touch(slots[passenger ? PASSENGER : DRIVER], TEMP, passenger ? "Passenger" : "Driver",
                Float.isNaN(degrees) ? value.toUpperCase(java.util.Locale.US) : value + "°", fraction, tint);
    }

    void showFan(int level) {
        touch(slots[CENTER], FAN, "Fan", Integer.toString(level), level, TEXT);
    }

    void showVolume(int level) {
        touch(slots[CENTER], VOLUME, "Volume", Integer.toString(level), level, TEXT);
    }

    /** Takes everything away at once, for when the screen is no longer ours to draw on. */
    void clear() {
        for (Slot slot : slots) slot.on = false;
        removeCallbacks(wake);
        invalidate();
    }

    private void touch(Slot slot, int kind, String caption, String value, float target, int tint) {
        long now = SystemClock.uptimeMillis();
        boolean fresh = !slot.on || slot.exiting || slot.kind != kind;
        if (fresh) {
            slot.kind = kind;
            slot.shown = 0;
            slot.enterAt = now;
        }
        slot.on = true;
        slot.exiting = false;
        slot.touchAt = now;
        slot.caption = caption;
        slot.value = value;
        slot.target = target;
        slot.tint = tint;
        slot.spinFrom = now;
        idleSent = false;
        removeCallbacks(wake);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float seconds = lastFrame == 0 ? 0.016f : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        boolean moving = false;
        long wakeAt = Long.MAX_VALUE;
        boolean any = false;

        for (int i = 0; i < slots.length; i++) {
            Slot slot = slots[i];
            if (!slot.on) continue;
            if (!slot.exiting && now - slot.touchAt >= HOLD_MS) {
                slot.exiting = true;
                slot.exitAt = now;
            }
            float enter = clamp((now - slot.enterAt) / (float) ENTER_MS);
            float exit = slot.exiting ? clamp((now - slot.exitAt) / (float) EXIT_MS) : 0;
            if (exit >= 1) {
                slot.on = false;
                continue;
            }
            any = true;
            // Values glide to their new place rather than jumping.
            float gap = slot.target - slot.shown;
            float range = slot.kind == TEMP ? 1 : slot.kind == FAN ? FAN_STEPS : VolumeFeedback.MAX;
            if (Math.abs(gap) > range * 0.004f) {
                slot.shown += gap * (1 - (float) Math.pow(0.0004, seconds));
                moving = true;
            } else {
                slot.shown = slot.target;
            }
            if (enter < 1 || slot.exiting || now - slot.spinFrom < SPIN_MS) moving = true;
            else wakeAt = Math.min(wakeAt, slot.touchAt + HOLD_MS);
            drawSlot(canvas, slot, i, enter, exit, now);
        }

        if (moving) postInvalidateOnAnimation();
        else if (wakeAt != Long.MAX_VALUE) postDelayed(wake, Math.max(1, wakeAt - now));
        if (!any) {
            lastFrame = 0;
            if (!idleSent) {
                idleSent = true;
                if (idleListener != null) idleListener.onIdle();
            }
        }
    }

    private void drawSlot(Canvas canvas, Slot slot, int index, float enter, float exit, long now) {
        float width = widthOf(slot);
        float left = index == DRIVER ? EDGE : index == PASSENGER ? getWidth() - EDGE - width : (getWidth() - width) / 2;
        float top = getHeight() - FLOOR - HEIGHT;
        float centerX = left + width / 2, centerY = top + HEIGHT / 2;

        // In: rise from below with a small overshoot, growing slightly. Out: sink and fade.
        float lift = (1 - spring(enter)) * 30 + exit * exit * 14;
        float grow = 0.92f + 0.08f * spring(enter) - 0.04f * exit;
        float alpha = clamp(enter * 2.2f) * (1 - exit);
        canvas.save();
        canvas.translate(0, lift);
        canvas.scale(grow, grow, centerX, centerY);

        // A soft shadow made of a few wider, fainter capsules.
        for (int i = 5; i >= 1; i--) {
            fill.setColor(fade(0xff000000, alpha * 0.05f));
            box.set(left - i * 3, top - i * 2 + 6, left + width + i * 3, top + HEIGHT + i * 3 + 6);
            canvas.drawRoundRect(box, HEIGHT / 2 + i * 3, HEIGHT / 2 + i * 3, fill);
        }
        box.set(left, top, left + width, top + HEIGHT);
        fill.setColor(fade(GLASS, alpha));
        canvas.drawRoundRect(box, HEIGHT / 2, HEIGHT / 2, fill);
        stroke.setStrokeWidth(1);
        stroke.setColor(fade(HAIRLINE, alpha));
        box.inset(0.5f, 0.5f);
        canvas.drawRoundRect(box, HEIGHT / 2, HEIGHT / 2, stroke);

        if (slot.kind == TEMP) drawTemperature(canvas, slot, left, top, alpha);
        else if (slot.kind == FAN) drawFan(canvas, slot, left, top, alpha, now);
        else drawVolume(canvas, slot, left, top, width, alpha);
        canvas.restore();
    }

    private void drawTemperature(Canvas canvas, Slot slot, float left, float top, float alpha) {
        float cx = left + HEIGHT / 2, cy = top + HEIGHT / 2, radius = 18;
        // A dial with a gap at the bottom, filling as it gets warmer.
        stroke.setStrokeWidth(4.5f);
        box.set(cx - radius, cy - radius, cx + radius, cy + radius);
        stroke.setColor(fade(TRACK, alpha));
        canvas.drawArc(box, 135, 270, false, stroke);
        if (slot.shown > 0.005f) {
            stroke.setColor(fade(slot.tint, alpha));
            canvas.drawArc(box, 135, 270 * slot.shown, false, stroke);
        }
        float textLeft = left + HEIGHT - 2;
        caption(canvas, slot.caption, textLeft, top + 24, alpha);
        text.setTextSize(30);
        text.setColor(fade(TEXT, alpha));
        canvas.drawText(slot.value, textLeft, top + 53, text);
    }

    private void drawFan(Canvas canvas, Slot slot, float left, float top, float alpha, long now) {
        float cx = left + HEIGHT / 2, cy = top + HEIGHT / 2;
        // The blades spin up and settle each time the speed changes.
        float spin = clamp((now - slot.spinFrom) / (float) SPIN_MS);
        float angle = 200 * (1 - (1 - spin) * (1 - spin) * (1 - spin));
        fill.setColor(fade(TEXT, alpha));
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(angle);
        for (int i = 0; i < 3; i++) {
            canvas.save();
            canvas.rotate(i * 120 + 14);
            box.set(-4.4f, -19, 4.4f, -3.5f);
            canvas.drawRoundRect(box, 4.4f, 4.4f, fill);
            canvas.restore();
        }
        fill.setColor(fade(GLASS, alpha));
        canvas.drawCircle(0, 0, 4.2f, fill);
        fill.setColor(fade(TEXT, alpha));
        canvas.drawCircle(0, 0, 2.2f, fill);
        canvas.restore();

        float textLeft = left + HEIGHT - 2;
        caption(canvas, slot.caption, textLeft, top + 23, alpha);
        // Seven bars that grow taller, filled up to the current speed.
        float bottom = top + 51;
        for (int i = 0; i < FAN_STEPS; i++) {
            float barLeft = textLeft + i * 13;
            float barHeight = 8 + i * 2.2f;
            float on = clamp(slot.shown - i);
            box.set(barLeft, bottom - barHeight, barLeft + 8, bottom);
            fill.setColor(fade(TRACK, alpha));
            canvas.drawRoundRect(box, 3, 3, fill);
            if (on > 0.01f) {
                fill.setColor(fade(TEXT, alpha * on));
                canvas.drawRoundRect(box, 3, 3, fill);
            }
        }
    }

    private void drawVolume(Canvas canvas, Slot slot, float left, float top, float width, float alpha) {
        float cx = left + HEIGHT / 2, cy = top + HEIGHT / 2;
        fill.setColor(fade(TEXT, alpha));
        canvas.save();
        canvas.translate(cx - 2, cy);
        canvas.scale(1.25f, 1.25f);
        canvas.drawPath(speaker, fill);
        stroke.setStrokeWidth(1.8f);
        stroke.setColor(fade(TEXT, alpha));
        if (slot.target <= 0) {
            canvas.drawLine(6, -4, 13, 4, stroke);
            canvas.drawLine(6, 4, 13, -4, stroke);
        } else {
            int waves = 1 + (slot.shown > 12 ? 1 : 0) + (slot.shown > 26 ? 1 : 0);
            for (int i = 1; i <= waves; i++) {
                float r = 3.5f + i * 3.5f;
                box.set(-r + 2, -r, r + 2, r);
                canvas.drawArc(box, -50, 100, false, stroke);
            }
        }
        canvas.restore();

        float trackLeft = left + HEIGHT + 8, trackRight = left + width - 70;
        box.set(trackLeft, cy - 3.5f, trackRight, cy + 3.5f);
        fill.setColor(fade(TRACK, alpha));
        canvas.drawRoundRect(box, 3.5f, 3.5f, fill);
        float reach = trackLeft + (trackRight - trackLeft) * clamp(slot.shown / VolumeFeedback.MAX);
        if (reach > trackLeft + 1) {
            box.right = Math.max(reach, trackLeft + 7);
            fill.setColor(fade(TEXT, alpha));
            canvas.drawRoundRect(box, 3.5f, 3.5f, fill);
        }
        text.setTextSize(30);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(fade(TEXT, alpha));
        canvas.drawText(slot.value, left + width - 26, cy + 10.5f, text);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void caption(Canvas canvas, String label, float x, float baseline, float alpha) {
        text.setTextSize(14);
        text.setColor(fade(CAPTION, alpha));
        canvas.drawText(label, x, baseline, text);
    }

    private float widthOf(Slot slot) {
        if (slot.kind == VOLUME) return 300;
        text.setTextSize(14);
        float captionWidth = text.measureText(slot.caption);
        if (slot.kind == FAN) return HEIGHT - 2 + Math.max(captionWidth, 7 * 13 - 5) + 28;
        text.setTextSize(30);
        return HEIGHT - 2 + Math.max(captionWidth, text.measureText(slot.value)) + 28;
    }

    static int tint(float degrees) {
        if (degrees <= TEMP_MID) return mix(COLD, NEUTRAL, clamp((degrees - TEMP_COLD) / (TEMP_MID - TEMP_COLD)));
        return mix(NEUTRAL, HOT, clamp((degrees - TEMP_MID) / (TEMP_HOT - TEMP_MID)));
    }

    static int mix(int from, int to, float amount) {
        int a = 0xff;
        int r = Math.round(((from >> 16) & 0xff) + (((to >> 16) & 0xff) - ((from >> 16) & 0xff)) * amount);
        int g = Math.round(((from >> 8) & 0xff) + (((to >> 8) & 0xff) - ((from >> 8) & 0xff)) * amount);
        int b = Math.round((from & 0xff) + ((to & 0xff) - (from & 0xff)) * amount);
        return a << 24 | r << 16 | g << 8 | b;
    }

    /** The same color with its opacity scaled. */
    static int fade(int argb, float factor) {
        int a = Math.round(((argb >>> 24) & 0xff) * clamp(factor));
        return a << 24 | (argb & 0xffffff);
    }

    /** Overshoots a little before settling, like a spring. */
    private static float spring(float t) {
        float u = t - 1;
        return u * u * (2.6f * u + 1.6f) + 1;
    }

    static float clamp(float value) {
        return value < 0 ? 0 : value > 1 ? 1 : value;
    }

    private static final class Slot {
        int kind, tint;
        boolean on, exiting;
        long enterAt, touchAt, exitAt, spinFrom;
        String caption = "", value = "";
        float shown, target;
    }
}
