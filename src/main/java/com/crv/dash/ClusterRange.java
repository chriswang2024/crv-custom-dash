package com.crv.dash;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.TextUtils;

/** Draws the optional range within the existing cluster cover. Coordinates are before CARD_DROP. */
final class ClusterRange {
    static final float FOOTER_RULE = 139;
    static final float FOOTER_BASELINE = 156;
    private static final int ACCENT = 0xffb7dbfa;
    private static final float GAP = 7;

    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path hose = new Path();
    private String reading;
    private RangePlacement placement;

    ClusterRange(Typeface face) {
        label.setTypeface(face);
        label.setColor(0xffb4b8c1);
        label.setTextSize(14);
        value.setTypeface(face);
        rule.setColor(0xff36424d);
        icon.setColor(ACCENT);
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeWidth(1.4f);
        icon.setStrokeJoin(Paint.Join.ROUND);
        icon.setStrokeCap(Paint.Cap.ROUND);
        hose.moveTo(9, 8);
        hose.lineTo(11, 8);
        hose.lineTo(11, 11);
        hose.quadTo(14, 14, 14, 10);
        hose.lineTo(14, 5);
        hose.lineTo(12, 3);
    }

    boolean set(String reading, RangePlacement placement) {
        if (TextUtils.equals(this.reading, reading) && this.placement == placement) return false;
        this.reading = reading;
        this.placement = placement;
        return true;
    }

    RangePlacement visiblePlacement() {
        return reading == null ? null : placement;
    }

    boolean has(RangePlacement placement) {
        return visiblePlacement() == placement;
    }

    /** The pump and the range, ending at the right edge of the music. */
    void drawFooter(Canvas canvas, float right) {
        value.setTextSize(18);
        value.setColor(0xfff3f4f7);
        float start = right - width() - 23;
        canvas.save();
        canvas.translate(start, FOOTER_BASELINE - 13);
        canvas.drawRect(1, 1, 9, 13, icon);
        canvas.drawLine(3, 6, 7, 6, icon);
        canvas.drawLine(0, 14, 10, 14, icon);
        canvas.drawPath(hose, icon);
        canvas.restore();
        drawText(canvas, start + 23, FOOTER_BASELINE);
    }

    void drawUnderDirections(Canvas canvas, float left) {
        value.setTextSize(19);
        value.setColor(ACCENT);
        canvas.drawRect(left, FOOTER_RULE, left + width(), FOOTER_RULE + 1, rule);
        drawText(canvas, left, FOOTER_BASELINE);
    }

    void drawUnderMetadata(Canvas canvas, float center, float baseline) {
        value.setTextSize(17);
        value.setColor(ACCENT);
        drawText(canvas, center - width() / 2, baseline);
    }

    /** Draws the inline range and returns the right edge for time, volume and skip feedback. */
    float drawBesidePlayback(Canvas canvas, float right, float baseline) {
        if (!has(RangePlacement.BESIDE_PLAYBACK)) return right;
        value.setTextSize(16);
        value.setColor(0xfff3f4f7);
        float left = right - width();
        canvas.drawRect(left - 8, baseline - 13, left - 7, baseline + 2, rule);
        drawText(canvas, left, baseline);
        return left - 15;
    }

    private float width() {
        return label.measureText("Range") + GAP + value.measureText(reading);
    }

    private void drawText(Canvas canvas, float left, float baseline) {
        canvas.drawText("Range", left, baseline, label);
        canvas.drawText(reading, left + label.measureText("Range") + GAP, baseline, value);
    }
}
