package com.crv.dash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

/**
 * Made-up banners for the demo. They are pictures like the ones cut from CarPlay, at about the same sizes,
 * so the demo goes through the same layout as live navigation.
 */
final class DemoCards {
    private DemoCards() {
    }

    static NavCard[] create(Context context) {
        Typeface face = ClusterView.typeface(context);
        return new NavCard[] {
            turn(face, ManeuverIcon.Maneuver.TURN_RIGHT, "0.2 mi", "Oak St"),
            turn(face, ManeuverIcon.Maneuver.TURN_LEFT, "500 ft", "Maple Ridge Rd"),
            turn(face, ManeuverIcon.Maneuver.FORK_RIGHT, "1.4 mi", "Route 9 North"),
            turn(face, ManeuverIcon.Maneuver.ROUNDABOUT, "300 ft", "Cedar Valley", "Memorial Pkwy"),
            new NavCard(icon(ManeuverIcon.Maneuver.STRAIGHT), null,
                    new Bitmap[] {text(face, "Proceed to", 31), text(face, "the route", 31)}, false),
        };
    }

    private static NavCard turn(Typeface bold, ManeuverIcon.Maneuver maneuver, String distance, String... street) {
        Bitmap[] lines = new Bitmap[street.length];
        for (int i = 0; i < street.length; i++) lines[i] = text(bold, street[i], 31);
        return new NavCard(icon(maneuver), text(bold, distance, 40), lines, false);
    }

    private static Bitmap icon(ManeuverIcon.Maneuver maneuver) {
        Bitmap bitmap = Bitmap.createBitmap(56, 56, Bitmap.Config.ARGB_8888);
        new ManeuverIcon().draw(new Canvas(bitmap), maneuver, 0, 0, 56);
        return bitmap;
    }

    /** Text with its ascender at the top of the picture, as CarPlay's cut-outs are. */
    private static Bitmap text(Typeface face, String value, float size) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(face);
        paint.setTextSize(size);
        paint.setColor(0xffffffff);
        int width = (int) Math.ceil(paint.measureText(value)) + 2;
        Bitmap bitmap = Bitmap.createBitmap(width, Math.round(size * 1.05f), Bitmap.Config.ARGB_8888);
        new Canvas(bitmap).drawText(value, 1, size * 0.8f, paint);
        return bitmap;
    }
}
