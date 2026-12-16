package com.crv.dash;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

/** Replaces only the time labels and playback track, in either layout. */
final class VolumeRow {
    private static final int HOLD_MS = 3000;
    private static final int FADE_MS = 180;
    private final View owner;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path speaker = new Path();
    private final RectF bounds = new RectF();
    private final Runnable fade;
    private long fadeAt;
    private int level;
    private String label;

    VolumeRow(View owner, Typeface face) {
        this.owner = owner;
        fade = owner::invalidate;
        track.setColor(0xff253e51);
        ink.setColor(0xff81d4ff);
        ink.setTypeface(face);
        ink.setTextSize(20);
        ink.setTextAlign(Paint.Align.CENTER);
        ink.setStrokeWidth(1.9f);
        ink.setStrokeCap(Paint.Cap.ROUND);
        speaker.moveTo(-11, -4);
        speaker.lineTo(-6, -4);
        speaker.lineTo(0, -9);
        speaker.lineTo(0, 9);
        speaker.lineTo(-6, 4);
        speaker.lineTo(-11, 4);
        speaker.close();
    }

    void show(int value) {
        level = value;
        label = Integer.toString(value);
        fadeAt = SystemClock.uptimeMillis() + HOLD_MS;
        owner.removeCallbacks(fade);
        owner.postDelayed(fade, HOLD_MS);
        owner.invalidate();
        Log.i("CrvVolume", "show " + level);
    }

    /** Gives the row up early, for feedback on another button. */
    void cancel() {
        fadeAt = 0;
        owner.removeCallbacks(fade);
    }

    /** Returns the opacity for the original progress row. Only the fade needs extra frames. */
    int draw(Canvas canvas, float left, float right, float y, float inset) {
        if (fadeAt == 0) return 255;
        long elapsed = SystemClock.uptimeMillis() - fadeAt;
        if (elapsed >= FADE_MS) {
            fadeAt = 0;
            Log.i("CrvVolume", "progress restored");
            return 255;
        }
        int alpha = elapsed <= 0 ? 255 : 255 - (int) (elapsed * 255 / FADE_MS);
        if (elapsed >= 0) owner.postInvalidateOnAnimation();
        ink.setAlpha(alpha);
        track.setAlpha(alpha);
        float start = left + inset, end = right - inset;
        bounds.set(start, y - 4, end, y + 4);
        canvas.drawRoundRect(bounds, 4, 4, track);
        if (level > 0) {
            bounds.right = start + (end - start) * level / VolumeFeedback.MAX;
            canvas.drawRoundRect(bounds, 4, 4, ink);
        }
        canvas.drawText(label, right - inset / 2, y + 7, ink);
        canvas.save();
        canvas.translate(left + inset / 2, y);
        canvas.drawPath(speaker, ink);
        ink.setStyle(Paint.Style.STROKE);
        if (level == 0) {
            canvas.drawLine(3, -4, 10, 4, ink);
            canvas.drawLine(3, 4, 10, -4, ink);
        } else {
            for (int i = 1; i <= 1 + (level > 12 ? 1 : 0) + (level > 26 ? 1 : 0); i++) {
                float r = i * 4;
                bounds.set(-r, -r, r, r);
                canvas.drawArc(bounds, -49, 98, false, ink);
            }
        }
        ink.setStyle(Paint.Style.FILL);
        canvas.restore();
        return 255 - alpha;
    }
}
