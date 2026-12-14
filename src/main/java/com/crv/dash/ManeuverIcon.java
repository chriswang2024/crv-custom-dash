package com.crv.dash;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Draws the demo's maneuver arrows with Canvas primitives. Live banners use CarPlay's own arrows. Every shape is laid out in a
 * 100 x 100 box. Left-hand maneuvers are mirrored right-hand ones. Only calls that exist on API 17 are used.
 */
final class ManeuverIcon {
    enum Maneuver {
        STRAIGHT, TURN_LEFT, TURN_RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, FORK_LEFT, FORK_RIGHT, UTURN, ROUNDABOUT,
        ARRIVE
    }

    private static final int WHITE = 0xffffffff;
    // The road not taken at a fork or roundabout.
    private static final int DIM = 0xff55616d;
    private static final float STROKE = 13;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);

    ManeuverIcon() {
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        fill.setColor(WHITE);
        hole.setColor(0xff000000);
    }

    void draw(Canvas canvas, Maneuver maneuver, float left, float top, float size) {
        canvas.save();
        canvas.translate(left, top);
        canvas.scale(size / 100f, size / 100f);
        switch (maneuver) {
            case TURN_LEFT:
                canvas.scale(-1, 1, 50, 50);
                turn(canvas);
                break;
            case TURN_RIGHT:
                turn(canvas);
                break;
            case SLIGHT_LEFT:
                canvas.scale(-1, 1, 50, 50);
                slight(canvas);
                break;
            case SLIGHT_RIGHT:
                slight(canvas);
                break;
            case FORK_LEFT:
                canvas.scale(-1, 1, 50, 50);
                fork(canvas);
                break;
            case FORK_RIGHT:
                fork(canvas);
                break;
            case UTURN:
                uTurn(canvas);
                break;
            case ROUNDABOUT:
                roundabout(canvas);
                break;
            case ARRIVE:
                arrive(canvas);
                break;
            case STRAIGHT:
            default:
                straight(canvas);
                break;
        }
        canvas.restore();
    }

    private void stroke(Canvas canvas, Path path, int color) {
        line.setColor(color);
        canvas.drawPath(path, line);
    }

    private void head(Canvas canvas, float tipX, float tipY, float ax, float ay, float bx, float by) {
        Path path = new Path();
        path.moveTo(tipX, tipY);
        path.lineTo(ax, ay);
        path.lineTo(bx, by);
        path.close();
        canvas.drawPath(path, fill);
    }

    private void straight(Canvas canvas) {
        Path path = new Path();
        path.moveTo(50, 92);
        path.lineTo(50, 28);
        stroke(canvas, path, WHITE);
        head(canvas, 50, 4, 28, 32, 72, 32);
    }

    private void turn(Canvas canvas) {
        Path path = new Path();
        path.moveTo(28, 92);
        path.lineTo(28, 52);
        path.quadTo(28, 36, 44, 36);
        path.lineTo(66, 36);
        stroke(canvas, path, WHITE);
        head(canvas, 94, 36, 64, 13, 64, 59);
    }

    private void slight(Canvas canvas) {
        Path path = new Path();
        path.moveTo(36, 92);
        path.lineTo(36, 62);
        path.lineTo(64, 34);
        stroke(canvas, path, WHITE);
        head(canvas, 84, 14, 48, 18, 80, 50);
    }

    private void fork(Canvas canvas) {
        Path other = new Path();
        other.moveTo(44, 64);
        other.lineTo(20, 30);
        stroke(canvas, other, DIM);
        Path path = new Path();
        path.moveTo(44, 92);
        path.lineTo(44, 64);
        path.lineTo(68, 40);
        stroke(canvas, path, WHITE);
        head(canvas, 88, 20, 52, 24, 84, 56);
    }

    private void uTurn(Canvas canvas) {
        Path path = new Path();
        path.moveTo(68, 92);
        path.lineTo(68, 40);
        path.arcTo(new RectF(32, 22, 68, 58), 0, -180);
        path.lineTo(32, 56);
        stroke(canvas, path, WHITE);
        head(canvas, 32, 82, 11, 54, 53, 54);
    }

    private void roundabout(Canvas canvas) {
        line.setColor(DIM);
        canvas.drawCircle(46, 46, 20, line);
        Path path = new Path();
        path.moveTo(46, 92);
        path.lineTo(46, 66);
        path.arcTo(new RectF(26, 26, 66, 66), 90, -135);
        path.lineTo(70, 22);
        stroke(canvas, path, WHITE);
        head(canvas, 90, 2, 57, 8, 84, 35);
    }

    private void arrive(Canvas canvas) {
        head(canvas, 50, 94, 25, 50, 75, 50);
        canvas.drawCircle(50, 36, 30, fill);
        canvas.drawCircle(50, 36, 12, hole);
    }
}
