package com.crv.dash;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.View;

/**
 * Moves the card from one song to the next, however the change came about. The wheel's Next and Previous buttons
 * also get an answer straight away, before the new song is known. Next fills the progress bar to the end and
 * Previous sends a streak back to the start.
 */
final class SkipMotion {
    interface Content { void draw(Canvas canvas); }

    private static final int APPEAR_MS = 100;
    private static final int SWEEP_MS = 450;
    private static final int REWIND_MS = 650;
    private static final int FADE_MS = 220;
    private static final int SLIDE_MS = 440;
    // New songs were reported 0.66 to 0.91 s after a press. One seen sooner answers an earlier press.
    private static final int SOONEST_MS = 600;
    // Without a new song by then, the press did nothing and normal progress returns.
    private static final int GIVE_UP_MS = 2500;

    private final View owner;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path symbol = new Path();
    private final RectF bounds = new RectF();
    private final Runnable redraw;

    // The progress row. A direction of 0 means there is nothing to show.
    private int direction;
    private long shownAt, pressedAt, releasedAt;
    private float sweepFrom;

    // The song area, before and after a change.
    private final RectF area = new RectF();
    private Bitmap before, after;
    private long slideAt;
    private int slideDirection;
    private float slideDistance;
    private boolean keepBefore;

    SkipMotion(View owner) {
        this.owner = owner;
        redraw = owner::invalidate;
        ink.setColor(0xff81d4ff);
        track.setColor(0xff253e51);
        // Two triangles and a bar, pointing right, centered on 0.
        triangle(-10);
        triangle(-1);
        symbol.addRect(8, -7, 10.5f, 7, Path.Direction.CW);
    }

    private void triangle(float left) {
        symbol.moveTo(left, -7);
        symbol.lineTo(left + 9, 0);
        symbol.lineTo(left, 7);
        symbol.close();
    }

    /** Starts the row, or restarts its symbol when the button is pressed again. */
    void press(int pressed, float progress) {
        long now = SystemClock.uptimeMillis();
        if (rowAlpha(now) == 0) {
            shownAt = now;
            sweepFrom = Math.max(0, progress);
        } else {
            sweepFrom = direction == SkipFeedback.NEXT ? filled(now) : 0;
        }
        direction = pressed;
        pressedAt = now;
        releasedAt = 0;
        owner.removeCallbacks(redraw);
        owner.postDelayed(redraw, GIVE_UP_MS);
        owner.invalidate();
    }

    /** Gives the row back to normal progress. */
    void release() {
        if (!waiting()) return;
        releasedAt = SystemClock.uptimeMillis();
        owner.invalidate();
    }

    /** A new song arrived. It ends the row unless it came too soon to answer the latest press. */
    void answer() {
        if (SystemClock.uptimeMillis() - pressedAt >= SOONEST_MS) release();
    }

    /** Whether a press has not been answered yet. */
    boolean waiting() {
        return direction != 0 && releasedAt == 0 && SystemClock.uptimeMillis() - pressedAt < GIVE_UP_MS;
    }

    /** Whether a new song now is most likely the answer to a press, even if the row has already gone. */
    boolean expectsSong() {
        return direction != 0 && SystemClock.uptimeMillis() - pressedAt < GIVE_UP_MS;
    }

    int direction() {
        return direction;
    }

    /** Takes the picture of the old song. Call before changing what the content draws. */
    boolean captureBefore(RectF songArea, Content content) {
        if (owner.getWidth() == 0 || owner.getHeight() == 0) return false;
        area.set(songArea);
        before = capture(before, content);
        return true;
    }

    /** Starts the change, after the content has moved to the new song. A direction of 0 fades in place. */
    void start(Content content, int slide, float distance, boolean keepOld) {
        after = capture(after, content);
        slideDirection = slide;
        slideDistance = distance;
        keepBefore = keepOld;
        slideAt = SystemClock.uptimeMillis();
        owner.invalidate();
    }

    private Bitmap capture(Bitmap reuse, Content content) {
        float scaleX = owner.getWidth() / 800f, scaleY = owner.getHeight() / 480f;
        int width = (int) Math.ceil(area.width() * scaleX), height = (int) Math.ceil(area.height() * scaleY);
        Bitmap bitmap = reuse != null && reuse.getWidth() == width && reuse.getHeight() == height
                ? reuse : Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(width / area.width(), height / area.height());
        canvas.translate(-area.left, -area.top);
        content.draw(canvas);
        return bitmap;
    }

    /** A layout switch invalidates the captured pictures, but leaves wheel feedback alone. */
    void cancelSlide() {
        slideAt = 0;
    }

    /** Draws the song area during a change. Returns false when the content should draw itself. */
    boolean drawSong(Canvas canvas) {
        if (slideAt == 0) return false;
        float progress = (SystemClock.uptimeMillis() - slideAt) / (float) SLIDE_MS;
        if (progress >= 1) {
            slideAt = 0;
            return false;
        }
        // The old song is nearly gone before the new one shows, so that the titles do not mix.
        float leaving = Math.min(1, progress / 0.4f);
        float arriving = Math.max(0, (progress - 0.34f) / 0.66f);
        drawPicture(canvas, before, -slideDirection * slideDistance * leaving * leaving, keepBefore ? 1 : 1 - leaving);
        drawPicture(canvas, after, slideDirection * slideDistance * (1 - easeOut(arriving)), arriving);
        owner.postInvalidateOnAnimation();
        return true;
    }

    private void drawPicture(Canvas canvas, Bitmap bitmap, float offset, float alpha) {
        if (alpha <= 0) return;
        picture.setAlpha(Math.round(alpha * 255));
        bounds.set(area);
        bounds.offset(offset, 0);
        canvas.drawBitmap(bitmap, null, bounds, picture);
    }

    /**
     * Draws the answer to a press over the progress row. The symbol takes the place of one time label and the
     * other label stays. Returns the opacity left for the normal row.
     */
    int drawRow(Canvas canvas, String position, String duration, float left, float right, float barLeft,
            float barRight, float barTop, float barBottom, float baseline, TextPaint time) {
        long now = SystemClock.uptimeMillis();
        float shown = rowAlpha(now);
        if (shown == 0) return 255;
        int alpha = Math.round(shown * 255);
        boolean next = direction == SkipFeedback.NEXT;
        time.setAlpha(alpha);
        time.setTextAlign(next ? Paint.Align.LEFT : Paint.Align.RIGHT);
        canvas.drawText(next ? position : duration, next ? left : right, baseline, time);

        float middle = (barTop + barBottom) / 2;
        track.setAlpha(alpha);
        ink.setAlpha(alpha);
        bounds.set(barLeft, middle - 4, barRight, middle + 4);
        canvas.drawRoundRect(bounds, 4, 4, track);
        float length = barRight - barLeft;
        if (next) {
            bounds.right = barLeft + length * filled(now);
        } else {
            // The front of the streak runs ahead and its tail catches up at the start of the bar.
            float rewind = Math.min(1, (now - pressedAt) / (float) REWIND_MS);
            bounds.left = barRight - length * easeOut(Math.min(1, rewind / 0.7f));
            bounds.right = barRight - length * rewind * rewind;
        }
        if (bounds.width() >= 1) canvas.drawRoundRect(bounds, 4, 4, ink);

        // The symbol swings in from behind and settles. It leaves before the time label it covers is back.
        ink.setAlpha(Math.round(Math.max(0, 2 * shown - 1) * 255));
        float settle = 1 - easeOut(Math.min(1, (now - pressedAt) / (float) SWEEP_MS));
        canvas.save();
        canvas.translate(next ? right - 12 : left + 12, middle);
        canvas.scale(direction, 1);
        canvas.translate(-9 * settle, 0);
        canvas.scale(1 + 0.35f * settle, 1 + 0.35f * settle);
        canvas.drawPath(symbol, ink);
        canvas.restore();

        boolean moving = now - pressedAt < (next ? SWEEP_MS : REWIND_MS) || now - shownAt < APPEAR_MS || now >= endOfRow();
        if (moving) owner.postInvalidateOnAnimation();
        return 255 - alpha;
    }

    /** How much of the bar Next has filled. */
    private float filled(long now) {
        return sweepFrom + (1 - sweepFrom) * easeOut(Math.min(1, (now - pressedAt) / (float) SWEEP_MS));
    }

    private long endOfRow() {
        return releasedAt != 0 ? releasedAt : pressedAt + GIVE_UP_MS;
    }

    private float rowAlpha(long now) {
        if (direction == 0) return 0;
        float appeared = Math.min(1, (now - shownAt + 16) / (float) APPEAR_MS);
        float left = 1 - Math.max(0, now - endOfRow()) / (float) FADE_MS;
        return Math.max(0, Math.min(appeared, left));
    }

    private static float easeOut(float value) {
        float rest = 1 - value;
        return 1 - rest * rest * rest;
    }
}
