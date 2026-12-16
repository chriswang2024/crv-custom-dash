package com.crv.dash;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** An on/off switch drawn as a pill with a sliding knob. It only draws: the row around it takes the touches. */
final class ToggleView extends View {
    private static final int OFF_TRACK = 0xff2a333e;
    private static final int OFF_KNOB = 0xff8f9ca9;
    private static final int ON_KNOB = 0xff04202e;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final ArgbEvaluator blend = new ArgbEvaluator();
    private final float density;
    private boolean checked;
    // 0 is off and 1 is on, and in between while the knob slides.
    private float position;
    private ValueAnimator slide;

    ToggleView(Context context, boolean checked) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        this.checked = checked;
        position = checked ? 1 : 0;
    }

    boolean isChecked() {
        return checked;
    }

    void setChecked(boolean value, boolean animate) {
        if (value == checked) return;
        checked = value;
        if (slide != null) slide.cancel();
        if (!animate) {
            position = value ? 1 : 0;
            invalidate();
            return;
        }
        slide = ValueAnimator.ofFloat(position, value ? 1 : 0);
        slide.setDuration(160);
        slide.addUpdateListener(animation -> {
            position = (Float) animation.getAnimatedValue();
            invalidate();
        });
        slide.start();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(Math.round(56 * density), Math.round(32 * density));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float width = getWidth(), height = getHeight();
        paint.setColor((Integer) blend.evaluate(position, OFF_TRACK, Ui.ACCENT));
        bounds.set(0, 0, width, height);
        canvas.drawRoundRect(bounds, height / 2, height / 2, paint);
        float inset = 4 * density, radius = height / 2 - inset;
        float x = height / 2 + (width - height) * position;
        paint.setColor((Integer) blend.evaluate(position, OFF_KNOB, ON_KNOB));
        canvas.drawCircle(x, height / 2, radius, paint);
    }
}
