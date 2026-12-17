package com.crv.dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/** Option B's climate and status strip, drawn in the launcher's 800 × 480 coordinate space. */
final class LauncherHeaderView extends View {
    static final int HEIGHT = 70;
    static final int MENU_X = 144, SOURCE_X = 213, ACTION_WIDTH = 66;
    static final int ACTION_TOP = 9, ACTION_BOTTOM = 61;

    private static final int TEXT = 0xfff5f6f8, MUTED = 0xffbec7d2, ICON = 0xffd6dbe2, DIM = 0xff64707d;
    private static final int BAR_LEFT = 39, BAR_RIGHT = 761, DRIVER_RIGHT = 130, PASSENGER_LEFT = 670;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF bounds = new RectF();
    private final Path path = new Path();
    private final LinearGradient rail = new LinearGradient(BAR_LEFT, 0, BAR_RIGHT, 0,
            new int[] {0xff243a4b, 0xff1c2731, 0xff151a20, 0xff151a20, 0xff282522, 0xff362b25},
            new float[] {0, .125f, .126f, .874f, .875f, 1}, Shader.TileMode.CLAMP);
    private String time = "", driver = "—", passenger = "—", heading = "—";
    private boolean gps, bluetooth;
    private int wifi = LauncherHeaderStatus.UNKNOWN, signal = LauncherHeaderStatus.UNKNOWN;
    private int volume = LauncherHeaderStatus.UNKNOWN;
    private final Runnable clearVolume = () -> {
        volume = LauncherHeaderStatus.UNKNOWN;
        describe();
        invalidate();
    };

    LauncherHeaderView(Context context, Typeface face) {
        super(context);
        text.setTypeface(face);
        text.setTextAlign(Paint.Align.CENTER);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void update(LauncherHeaderStatus status) {
        time = status.time();
        driver = temperature(status.driver);
        passenger = temperature(status.passenger);
        heading = status.heading;
        gps = status.gps;
        bluetooth = status.bluetooth();
        wifi = status.wifi();
        signal = status.phoneSignal;
        volume = status.volume();
        removeCallbacks(clearVolume);
        if (volume != LauncherHeaderStatus.UNKNOWN) postDelayed(clearVolume, status.volumeRemaining());
        describe();
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(clearVolume);
        super.onDetachedFromWindow();
    }

    private void describe() {
        setContentDescription("Time " + time + ", driver temperature " + driver
                + ", passenger temperature " + passenger + ", heading " + heading
                + (gps ? ", GPS fixed" : "") + (bluetooth ? ", Bluetooth connected" : "")
                + (wifi > 0 ? ", Wi-Fi connected" : "")
                + (signal >= 0 ? ", phone signal " + signal + " of 4" : "")
                + (volume >= 0 ? ", volume " + volume : ""));
    }

    private static String temperature(String value) {
        if (value == null || value.isEmpty()) return "—";
        return Float.isNaN(HeaderEvent.degrees(value)) ? value : value + "°";
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.save();
        canvas.scale(getWidth() / (float) HomeView.WIDTH, getHeight() / (float) HEIGHT);
        bounds.set(BAR_LEFT + .5f, ACTION_TOP + .5f, BAR_RIGHT - .5f, ACTION_BOTTOM - .5f);
        paint.setShader(rail);
        canvas.drawRoundRect(bounds, 18, 18, paint);
        paint.setShader(null);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1);
        stroke.setColor(0xff303841);
        canvas.drawRoundRect(bounds, 18, 18, stroke);

        divider(canvas, DRIVER_RIGHT, 10, 60, 0xff34424d);
        divider(canvas, PASSENGER_LEFT, 10, 60, 0xff463831);
        action(canvas, MENU_X, "Menu");
        action(canvas, SOURCE_X, "Source");
        write(canvas, "Driver", 85, 28, 10, MUTED);
        write(canvas, driver, 85, 48, 20, 0xffc9e9ff);
        write(canvas, "Passenger", 715, 28, 10, MUTED);
        write(canvas, passenger, 715, 48, 20, 0xffffe2c7);

        drawGps(canvas, 363, 35);
        write(canvas, heading, 388, 40, 14, 0xffcbd2db);
        divider(canvas, 414, 23, 48, 0xff333943);
        drawBluetooth(canvas, 438, 35);
        drawWifi(canvas, 469, 35);
        drawSignal(canvas, 499, 35);
        if (volume >= 0) drawVolume(canvas);
        write(canvas, time, 619, 44, 26, TEXT);
        canvas.restore();
    }

    private void drawVolume(Canvas canvas) {
        bounds.set(522, 17, 575, 53);
        paint.setColor(0xff242c36);
        canvas.drawRoundRect(bounds, 9, 9, paint);
        write(canvas, "Volume", 548.5f, 30, 10, MUTED);
        write(canvas, Integer.toString(volume), 548.5f, 46, 14, TEXT);
    }

    private void action(Canvas canvas, int x, String label) {
        bounds.set(x, 18, x + ACTION_WIDTH, 52);
        paint.setColor(0xff242c36);
        canvas.drawRoundRect(bounds, 9, 9, paint);
        write(canvas, label, x + ACTION_WIDTH / 2f, 41, 16, TEXT);
    }

    private void write(Canvas canvas, String words, float x, float baseline, float size, int color) {
        text.setTextSize(size);
        text.setColor(color);
        canvas.drawText(words, x, baseline, text);
    }

    private void divider(Canvas canvas, float x, float top, float bottom, int color) {
        paint.setColor(color);
        canvas.drawRect(x, top, x + 1, bottom, paint);
    }

    private void drawGps(Canvas canvas, float x, float y) {
        paint.setColor(gps ? 0xffa7bdd0 : DIM);
        path.reset();
        path.moveTo(x - 5.5f, y - .7f);
        path.lineTo(x + 5.4f, y - 5.5f);
        path.lineTo(x + .9f, y + 5.6f);
        path.lineTo(x - .5f, y + .7f);
        path.close();
        canvas.drawPath(path, paint);
    }

    private void drawBluetooth(Canvas canvas, float x, float y) {
        stroke.setStrokeWidth(1.65f);
        stroke.setColor(bluetooth ? ICON : DIM);
        path.reset();
        path.moveTo(x - 4, y - 4);
        path.lineTo(x + 3.8f, y + 3);
        path.lineTo(x, y + 6.8f);
        path.lineTo(x, y - 6.8f);
        path.lineTo(x + 3.8f, y - 3);
        path.lineTo(x - 4, y + 4);
        canvas.drawPath(path, stroke);
    }

    private void drawWifi(Canvas canvas, float x, float y) {
        y += 4.6f;
        for (int arc = 1; arc <= 3; arc++) {
            float radius = 1.7f + 3.2f * arc;
            bounds.set(x - radius, y - radius, x + radius, y + radius);
            stroke.setColor(arc <= wifi ? ICON : DIM);
            canvas.drawArc(bounds, 230, 80, false, stroke);
        }
        paint.setColor(wifi > 0 ? ICON : DIM);
        canvas.drawCircle(x, y, 1.45f, paint);
    }

    private void drawSignal(Canvas canvas, float x, float y) {
        for (int bar = 0; bar < 4; bar++) {
            float left = x - 8 + bar * 4.25f, bottom = y + 6;
            paint.setColor(bar < signal ? ICON : DIM);
            bounds.set(left, bottom - 4 - 3 * bar, left + 2.8f, bottom);
            canvas.drawRoundRect(bounds, .8f, .8f, paint);
        }
    }
}
