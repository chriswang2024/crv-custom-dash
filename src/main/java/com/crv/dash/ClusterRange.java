package com.crv.dash;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.TextUtils;

/**
 * Draws the optional range in the corner left of the factory outside temperature: a pump and the number, sized and
 * colored like the factory readouts. Coordinates are screen coordinates, not the card's.
 */
final class ClusterRange {
    // The corner below the page cover. A ruler pattern on 2026-12-23 showed about x 28..171 and y 222..268. The
    // baseline and gray match the factory temperature and odometer, judged from a photo of the cluster.
    private static final float LEFT = 28;
    private static final float BASELINE = 248;
    private static final float ICON_SCALE = 1.3f;
    private static final int GRAY = 0xffcdd1d7;

    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backing = new Paint();
    private final Path hose = new Path();
    private String reading;

    ClusterRange(Typeface face) {
        value.setTypeface(face);
        value.setTextSize(26);
        value.setColor(GRAY);
        backing.setColor(0xff000000);
        icon.setColor(GRAY);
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

    /** A null reading hides the range. Returns whether anything changed. */
    boolean set(String reading) {
        if (TextUtils.equals(this.reading, reading)) return false;
        this.reading = reading;
        return true;
    }

    void draw(Canvas canvas) {
        if (reading == null) return;
        float textLeft = LEFT + 23 * ICON_SCALE;
        canvas.drawRect(LEFT - 4, BASELINE - 22, textLeft + value.measureText(reading) + 4, BASELINE + 7, backing);
        canvas.save();
        canvas.scale(ICON_SCALE, ICON_SCALE, LEFT, BASELINE);
        canvas.translate(LEFT, BASELINE - 13);
        canvas.drawRect(1, 1, 9, 13, icon);
        canvas.drawLine(3, 6, 7, 6, icon);
        canvas.drawLine(0, 14, 10, 14, icon);
        canvas.drawPath(hose, icon);
        canvas.restore();
        canvas.drawText(reading, textLeft, BASELINE, value);
    }
}
