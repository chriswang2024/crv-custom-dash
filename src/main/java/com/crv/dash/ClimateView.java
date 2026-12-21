package com.crv.dash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.View;

import java.util.Date;

/**
 * A new look for the factory climate screen, after the climate controls in CarPlay Ultra: black, gray cards, white
 * for whatever is chosen, round airflow buttons, a capsule for the fan and the cabin seen from above with the
 * temperatures on the seats.
 *
 * It is only a picture over the whole 800 x 480 screen, with each control where the factory has its own, so that a
 * tap goes straight through to the real one. Controls are read back by looking through a one-pixel hole at each
 * probe point of ClimateState, so those pixels are left clear. They sit in the corners of the A/C row, beside the
 * airflow buttons and in the dots under the fan capsule.
 */
final class ClimateView extends View {
    static final int WIDTH = 800, HEIGHT = 480;
    /** The factory top bar, which the picture covers, is this tall. */
    static final int FACTORY_HEADER = 63;

    private static final int CARD = 0xff1c1c1e, CARD_EDGE = 0x1fffffff, CONTROL = 0xff343437, OFF_PILL = 0xff636366;
    private static final int WHITE = 0xffffffff, INK = 0xff0a0a0c, QUIET = 0xff98989f, BLUE = 0xff007aff;
    private static final float CARD_LEFT = 158, CARD_RIGHT = 780, CARD_RADIUS = 30;
    private static final float MIDDLE = (CARD_LEFT + CARD_RIGHT) / 2;
    private static final float AC_TOP = 94, AC_BOTTOM = 150, AC_RADIUS = 28;
    private static final float MODE_Y = 207, MODE_RADIUS = 35;
    private static final float FAN_LEFT = 176, FAN_RIGHT = 762, FAN_TOP = 370, FAN_BOTTOM = 428, FAN_RADIUS = 29;
    private static final float DRIVER_X = 45, PASSENGER_X = 115, SEAT_Y = 258, SEAT_RADIUS = 31;
    private static final String[] MODE_NAMES = {"Face", "Face & feet", "Feet", "Feet & defrost"};
    private static final long VOLUME_MS = 2200, FLASH_MS = 1600;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint iconPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint copy = new Paint(), clear = new Paint();
    private final RectF box = new RectF();
    private final Path path = new Path(), blade = new Path(), speaker = new Path();
    /** Everything that never changes, drawn once. */
    private final Bitmap still = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
    private Bitmap[] icons;

    private ClimateState state;
    private String passenger, driver, clock = "";
    private long clockSecond = -1;
    // Each glides toward its target: 0 is off and 1 is on, except acAt (0 On, 1 Off) and fanAt (steps).
    private float acAt, acLit, fanAt, fanLit, volumeLit, volumeAt, passengerLit, driverLit;
    private final float[] modeLit = new float[4];
    private int volume;
    private long volumeUntil, passengerUntil, driverUntil, lastFrame;

    ClimateView(Context context, Typeface face) {
        super(context);
        text.setTypeface(face);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        copy.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        // One of four fan blades: narrow at the hub, full and slightly swept at the tip.
        blade.moveTo(1.5f, -3);
        blade.cubicTo(-3, -7, -10, -10, -9, -16);
        blade.cubicTo(-8, -22, 4, -23, 8, -18);
        blade.cubicTo(11, -14, 6, -8, 3, -2);
        blade.close();
        speaker.moveTo(-9, -4);
        speaker.lineTo(-4, -4);
        speaker.lineTo(2, -9);
        speaker.lineTo(2, 9);
        speaker.lineTo(-4, 4);
        speaker.lineTo(-9, 4);
        speaker.close();
        drawStill(new Canvas(still));
    }

    /** The factory's own airflow pictures, in mode order. Without them the names alone are shown. */
    void setIcons(Bitmap[] pictures) {
        if (pictures == null) return;
        icons = new Bitmap[pictures.length];
        for (int i = 0; i < pictures.length; i++) icons[i] = stencil(pictures[i]);
    }

    /** Keeps only the white part of a factory picture, without its dark outline, so it can take any color. */
    private static Bitmap stencil(Bitmap picture) {
        int w = picture.getWidth(), h = picture.getHeight();
        int[] pixels = new int[w * h];
        picture.getPixels(pixels, 0, w, 0, 0, w, h);
        for (int i = 0; i < pixels.length; i++) {
            float light = BubbleView.clamp(((pixels[i] >> 8 & 0xff) - 50) / 170f);
            pixels[i] = Math.round((pixels[i] >>> 24) * light) << 24 | 0xffffff;
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
    }

    /** Back to nothing chosen, for when the screen opens again. What is chosen then fades in. */
    void reset() {
        state = null;
        acLit = fanLit = volumeLit = passengerLit = driverLit = 0;
        for (int i = 0; i < 4; i++) modeLit[i] = 0;
        volumeUntil = passengerUntil = driverUntil = lastFrame = 0;
        updateClock();
        invalidate();
    }

    /** The state read from the factory screen, or a guess from a tap. */
    void setState(ClimateState next) {
        if (next.same(state)) return;
        if (state == null) {
            acAt = next.acOff ? 1 : 0;
            fanAt = next.fan;
        }
        state = next;
        invalidate();
    }

    /** With `flash`, the seat whose temperature changed lights up for a moment. */
    void setTemperatures(String newPassenger, String newDriver, boolean flash) {
        long until = SystemClock.uptimeMillis() + FLASH_MS;
        if (flash && newPassenger != null && !newPassenger.equals(passenger)) passengerUntil = until;
        if (flash && newDriver != null && !newDriver.equals(driver)) driverUntil = until;
        passenger = newPassenger;
        driver = newDriver;
        invalidate();
    }

    void showVolume(int level) {
        volume = level;
        if (volumeLit < 0.05f) volumeAt = level;
        volumeUntil = SystemClock.uptimeMillis() + VOLUME_MS;
        invalidate();
    }

    void updateClock() {
        // The foreground watch runs every 50 ms. Check for clock and time-format changes once a second.
        long millis = System.currentTimeMillis();
        if (millis / 1000 == clockSecond) return;
        clockSecond = millis / 1000;
        String now = DateFormat.format(DateFormat.is24HourFormat(getContext()) ? "kk:mm" : "h:mm", new Date(millis))
                .toString();
        if (now.equals(clock)) return;
        clock = now;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float seconds = lastFrame == 0 ? 0.016f : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        boolean moving = glide(1 - (float) Math.pow(0.0003, seconds), now);

        canvas.drawBitmap(still, 0, 0, copy);
        drawTitle(canvas);
        drawAc(canvas);
        drawModes(canvas);
        drawFan(canvas);
        drawSeat(canvas, DRIVER_X, driver, driverLit);
        drawSeat(canvas, PASSENGER_X, passenger, passengerLit);
        // Pinholes onto the factory screen, which is how its state is read.
        for (int[] probe : ClimateState.PROBES)
            canvas.drawRect(probe[0], probe[1], probe[0] + 1, probe[1] + 1, clear);

        if (moving) {
            postInvalidateOnAnimation();
        } else {
            lastFrame = 0;
            long next = Long.MAX_VALUE;
            for (long until : new long[] {volumeUntil, passengerUntil, driverUntil})
                if (until > now) next = Math.min(next, until);
            if (next != Long.MAX_VALUE) postInvalidateDelayed(next - now + 1);
        }
    }

    /** Moves everything a step closer to where it belongs. Returns whether anything still has some way to go. */
    private boolean glide(float k, long now) {
        boolean on = state != null && state.acOn, off = state != null && state.acOff;
        float acGoal = off ? 1 : on ? 0 : acAt, acShown = on || off ? 1 : 0;
        float fanGoal = state == null ? 0 : state.fan, fanShown = state == null ? 0 : 1;
        float volumeShown = now < volumeUntil ? 1 : 0;
        float passengerShown = now < passengerUntil ? 1 : 0, driverShown = now < driverUntil ? 1 : 0;
        acAt = approach(acAt, acGoal, k);
        acLit = approach(acLit, acShown, k);
        fanAt = approach(fanAt, fanGoal, k);
        fanLit = approach(fanLit, fanShown, k);
        volumeLit = approach(volumeLit, volumeShown, k);
        volumeAt = approach(volumeAt, volume, k);
        passengerLit = approach(passengerLit, passengerShown, k);
        driverLit = approach(driverLit, driverShown, k);
        boolean moving = acAt != acGoal || acLit != acShown || fanAt != fanGoal || fanLit != fanShown
                || volumeLit != volumeShown || volumeLit > 0 && volumeAt != volume
                || passengerLit != passengerShown || driverLit != driverShown;
        for (int i = 0; i < 4; i++) {
            float goal = state != null && state.mode == i ? 1 : 0;
            modeLit[i] = approach(modeLit[i], goal, k);
            moving |= modeLit[i] != goal;
        }
        return moving;
    }

    private void drawStill(Canvas c) {
        c.drawColor(0xff000000);
        card(c, 76, 280);
        card(c, 292, 466);
        fill.setColor(CONTROL);
        box.set(ClimateState.AC[0][0], AC_TOP, ClimateState.AC[1][2], AC_BOTTOM);
        c.drawRoundRect(box, AC_RADIUS, AC_RADIUS, fill);
        box.set(FAN_LEFT, FAN_TOP, FAN_RIGHT, FAN_BOTTOM);
        c.drawRoundRect(box, FAN_RADIUS, FAN_RADIUS, fill);
        // A dot for each speed. The pinholes are in the middle of these.
        fill.setColor(0xff5e6270);
        for (int i = 0; i < ClimateState.FAN_STEPS; i++) {
            int[] probe = ClimateState.PROBES[6 + i];
            c.drawCircle(probe[0] + 0.5f, probe[1] + 0.5f, 2.5f, fill);
        }
        write(c, "Fan", ClimateState.AC[0][0] + 8, 346, 26, WHITE, Paint.Align.LEFT);
        drawCabin(c);
    }

    private void card(Canvas c, float top, float bottom) {
        box.set(CARD_LEFT, top, CARD_RIGHT, bottom);
        fill.setColor(CARD);
        c.drawRoundRect(box, CARD_RADIUS, CARD_RADIUS, fill);
        box.inset(0.5f, 0.5f);
        line.setStrokeWidth(1);
        line.setColor(CARD_EDGE);
        c.drawRoundRect(box, CARD_RADIUS, CARD_RADIUS, line);
    }

    /** The cabin from above, lit softly in the middle and fading into the black around it. */
    private void drawCabin(Canvas c) {
        float middle = (DRIVER_X + PASSENGER_X) / 2;
        // Dashboard and steering wheel.
        shape(c, 8, 128, 152, 150, 11, 0xff3c3c3f, 0xff1e1e20);
        line.setStrokeWidth(4);
        line.setColor(0xff48484a);
        box.set(DRIVER_X - 19, 150, DRIVER_X + 19, 174);
        c.drawOval(box, line);
        // Console.
        shape(c, middle - 4, 158, middle + 4, 322, 4, 0xff2c2c2e, 0xff161618);
        for (float x : new float[] {DRIVER_X, PASSENGER_X}) {
            shape(c, x - 29, 188, x + 29, 262, 15, 0xff4a4a4d, 0xff38383a); // cushion
            shape(c, x - 32, 246, x + 32, 312, 17, 0xff5a5a5e, 0xff303032); // backrest
            shape(c, x - 15, 304, x + 15, 324, 9, 0xff4a4a4d, 0xff2a2a2c); // headrest
        }
        // Rear bench.
        shape(c, 12, 342, 148, 396, 17, 0xff3c3c3f, 0xff2a2a2c);
        shape(c, 8, 384, 152, 440, 19, 0xff48484b, 0xff1c1c1e);
        line.setStrokeWidth(1.5f);
        line.setColor(0xff101012);
        c.drawLine(middle - 22, 348, middle - 22, 436, line);
        c.drawLine(middle + 22, 348, middle + 22, 436, line);
        fill.setColor(0xff000000);
        fill.setShader(new RadialGradient(middle, 262, 190, new int[] {0x00000000, 0x00000000, 0xd9000000},
                new float[] {0, 0.45f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 100, CARD_LEFT, HEIGHT, fill);
        fill.setShader(null);
    }

    private void shape(Canvas c, float left, float top, float right, float bottom, float radius, int from, int to) {
        box.set(left, top, right, bottom);
        fill.setColor(0xff000000);
        fill.setShader(new LinearGradient(0, top, 0, bottom, from, to, Shader.TileMode.CLAMP));
        c.drawRoundRect(box, radius, radius, fill);
        fill.setShader(null);
        box.inset(0.5f, 0.5f);
        line.setStrokeWidth(1);
        line.setColor(0x14ffffff);
        c.drawRoundRect(box, radius, radius, line);
    }

    /** The time, and the name of the screen, which makes way for the volume while that changes. */
    private void drawTitle(Canvas c) {
        write(c, clock, (DRIVER_X + PASSENGER_X) / 2, 50, 27, WHITE, Paint.Align.CENTER);
        if (volumeLit < 1) write(c, "Climate", MIDDLE, 50, 27, BubbleView.fade(WHITE, 1 - volumeLit), Paint.Align.CENTER);
        if (volumeLit <= 0) return;
        box.set(MIDDLE - 150, 17, MIDDLE + 150, 63);
        fill.setColor(BubbleView.fade(CONTROL, volumeLit));
        c.drawRoundRect(box, 23, 23, fill);
        c.save();
        c.translate(MIDDLE - 121, 40);
        fill.setColor(BubbleView.fade(WHITE, volumeLit));
        c.drawPath(speaker, fill);
        line.setStrokeWidth(2.4f);
        line.setColor(BubbleView.fade(WHITE, volumeLit));
        for (int i = 0; i < 2; i++) {
            box.set(-3 - i * 5, -6 - i * 5, 9 + i * 5, 6 + i * 5);
            c.drawArc(box, -42, 84, false, line);
        }
        c.restore();
        float left = MIDDLE - 92, right = MIDDLE + 92;
        box.set(left, 36, right, 44);
        fill.setColor(BubbleView.fade(0x40ffffff, volumeLit));
        c.drawRoundRect(box, 4, 4, fill);
        if (volumeAt > 0.1f) {
            box.right = left + Math.max(8, (right - left) * BubbleView.clamp(volumeAt / VolumeFeedback.MAX));
            fill.setColor(BubbleView.fade(WHITE, volumeLit));
            c.drawRoundRect(box, 4, 4, fill);
        }
        write(c, Integer.toString(volume), MIDDLE + 119, 48, 22, BubbleView.fade(WHITE, volumeLit), Paint.Align.CENTER);
    }

    private void drawAc(Canvas c) {
        int[] on = ClimateState.AC[0], off = ClimateState.AC[1];
        if (acLit > 0) {
            float half = (off[2] - on[0]) / 2f, left = on[0] + half * acAt;
            box.set(left + 4, AC_TOP + 4, left + half - 4, AC_BOTTOM - 4);
            // On is bright, because the system is doing something. Off is a quieter gray.
            fill.setColor(BubbleView.fade(BubbleView.mix(WHITE, OFF_PILL, acAt), acLit));
            c.drawRoundRect(box, AC_RADIUS - 4, AC_RADIUS - 4, fill);
        }
        float baseline = (AC_TOP + AC_BOTTOM) / 2 + 8.5f;
        write(c, "A/C On", (on[0] + on[2]) / 2f, baseline, 24,
                BubbleView.mix(WHITE, BLUE, acLit * (1 - acAt)), Paint.Align.CENTER);
        write(c, "A/C Off", (off[0] + off[2]) / 2f, baseline, 24, WHITE, Paint.Align.CENTER);
    }

    private void drawModes(Canvas c) {
        for (int i = 0; i < 4; i++) {
            int[] r = ClimateState.MODES[i];
            float x = (r[0] + r[2]) / 2f, lit = modeLit[i];
            fill.setColor(BubbleView.mix(CONTROL, WHITE, lit));
            c.drawCircle(x, MODE_Y, MODE_RADIUS, fill);
            if (icons != null) {
                float w = icons[i].getWidth() * 0.41f, h = icons[i].getHeight() * 0.41f;
                box.set(x - w, MODE_Y - h, x + w, MODE_Y + h);
                iconPaint.setColorFilter(new PorterDuffColorFilter(BubbleView.mix(WHITE, INK, lit),
                        PorterDuff.Mode.SRC_IN));
                c.drawBitmap(icons[i], null, box, iconPaint);
            }
            write(c, MODE_NAMES[i], x, 265, 16, BubbleView.mix(QUIET, WHITE, lit), Paint.Align.CENTER);
        }
    }

    /** A capsule that fills from the left, with the fan on the filled part, as the one in CarPlay Ultra laid flat. */
    private void drawFan(Canvas c) {
        int shown = state == null ? 0 : state.fan;
        if (state != null) write(c, shown == 0 ? "Off" : Integer.toString(shown), ClimateState.AC[1][2] - 8, 346, 26,
                BubbleView.fade(QUIET, fanLit), Paint.Align.RIGHT);
        float first = ClimateState.FAN_WIDTH - 1, step = ClimateState.FAN_LEFT[1] - ClimateState.FAN_LEFT[0];
        float length = fanAt >= 1 ? first + (fanAt - 1) * step : first * fanAt;
        if (length > 1) {
            float right = Math.min(FAN_RIGHT, FAN_LEFT + length);
            // Flat at the end, except where it meets the round end of the capsule.
            float end = Math.max(0, FAN_RADIUS - (FAN_RIGHT - right)), start = Math.min(FAN_RADIUS, length / 2);
            box.set(FAN_LEFT, FAN_TOP, right, FAN_BOTTOM);
            path.reset();
            path.addRoundRect(box, new float[] {start, start, end, end, end, end, start, start}, Path.Direction.CW);
            fill.setColor(BubbleView.fade(WHITE, fanLit));
            c.drawPath(path, fill);
        }
        float filled = BubbleView.clamp(fanAt) * fanLit;
        c.save();
        c.translate(ClimateState.FAN_LEFT[0] + ClimateState.FAN_WIDTH / 2f + 2, (FAN_TOP + FAN_BOTTOM) / 2);
        c.rotate(fanAt * 90);
        c.scale(0.86f, 0.86f);
        fill.setColor(BubbleView.mix(QUIET, INK, filled));
        for (int i = 0; i < 4; i++) {
            c.drawPath(blade, fill);
            c.rotate(90);
        }
        c.restore();
    }

    /** The temperature on a seat. It is only shown here, as the knobs set it. */
    private void drawSeat(Canvas c, float x, String value, float lit) {
        fill.setColor(BubbleView.mix(0xf0101012, WHITE, lit));
        c.drawCircle(x, SEAT_Y, SEAT_RADIUS, fill);
        String shown = value == null ? "–" : value.toUpperCase(java.util.Locale.US);
        write(c, shown, x, SEAT_Y + 9.5f, 27, BubbleView.mix(WHITE, INK, lit), Paint.Align.CENTER);
    }

    private void write(Canvas c, String words, float x, float baseline, float size, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTextAlign(align);
        text.setColor(color);
        c.drawText(words, x, baseline, text);
    }

    private static float approach(float value, float goal, float k) {
        float next = value + (goal - value) * k;
        return Math.abs(goal - next) < 0.004f ? goal : next;
    }
}
