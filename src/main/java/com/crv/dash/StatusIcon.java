package com.crv.dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** The round mark beside a check: a tick, a cross, an exclamation mark, a dot, or a ring that turns. */
final class StatusIcon extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF ring = new RectF();
    private final float size;
    private int state = SetupCheck.PENDING;

    StatusIcon(Context context, float sizeDp) {
        super(context);
        size = sizeDp * context.getResources().getDisplayMetrics().density;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    void setState(int value) {
        if (value == state) return;
        state = value;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(Math.round(size), Math.round(size));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float s = size, middle = s / 2;
        paint.setStyle(Paint.Style.FILL);
        if (state == SetupCheck.RUNNING) {
            float stroke = s * 0.1f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setColor(0xff1d3a4c);
            ring.set(stroke / 2, stroke / 2, s - stroke / 2, s - stroke / 2);
            canvas.drawOval(ring, paint);
            paint.setColor(Ui.ACCENT);
            canvas.drawArc(ring, SystemClock.uptimeMillis() % 900 * 360f / 900, 100, false, paint);
            postInvalidateOnAnimation();
            return;
        }
        int back = Ui.IDLE_BACK, ink = Ui.DIM;
        if (state == SetupCheck.OK) { back = Ui.OK_BACK; ink = Ui.OK; }
        else if (state == SetupCheck.WARN) { back = Ui.WARN_BACK; ink = Ui.WARN; }
        else if (state == SetupCheck.FAIL) { back = Ui.BAD_BACK; ink = Ui.BAD; }
        paint.setColor(back);
        canvas.drawCircle(middle, middle, middle, paint);

        paint.setColor(ink);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(s * 0.09f);
        path.reset();
        if (state == SetupCheck.OK) {
            path.moveTo(s * 0.29f, s * 0.52f);
            path.lineTo(s * 0.44f, s * 0.67f);
            path.lineTo(s * 0.72f, s * 0.36f);
            canvas.drawPath(path, paint);
        } else if (state == SetupCheck.FAIL) {
            canvas.drawLine(s * 0.34f, s * 0.34f, s * 0.66f, s * 0.66f, paint);
            canvas.drawLine(s * 0.66f, s * 0.34f, s * 0.34f, s * 0.66f, paint);
        } else if (state == SetupCheck.WARN) {
            canvas.drawLine(middle, s * 0.28f, middle, s * 0.56f, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(middle, s * 0.70f, s * 0.055f, paint);
        } else {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(middle, middle, s * 0.05f, paint);
        }
    }
}
