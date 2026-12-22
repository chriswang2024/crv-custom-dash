package com.crv.dash;

/**
 * Cuts the cover art out of an 800 x 480 CarPlay frame, for songs where the head unit provides none.
 *
 * Three screens show the current song's cover in a fixed place: Now Playing, the Dashboard's music widget,
 * and the smaller widget the Dashboard uses during navigation. Each is recognized by its previous and next
 * buttons, two solid triangles whose color follows the light or dark appearance.
 *
 * This class has no Android dependencies, so it can be tested on a computer against screenshots.
 */
final class CoverParser {
    // Larger covers rank higher, and may replace a smaller copy of the same picture.
    static final int RANK_SMALL_WIDGET = 1;
    static final int RANK_WIDGET = 2;
    static final int RANK_NOW_PLAYING = 3;

    /** A square picture as ARGB pixels, row by row. */
    static final class Cover {
        final int size;
        final int[] pixels;
        final int rank;
        /** The picture in the form the app draws, made once on first use. */
        Object image;

        Cover(int size, int[] pixels, int rank) {
            this.size = size;
            this.pixels = pixels;
            this.rank = rank;
        }
    }

    /** Where a screen draws its two buttons. Each is a pair of triangles, one after the other. */
    private static final class Buttons {
        final double previous, next, triangle, middle, half;

        Buttons(double previous, double next, double triangle, double middle, double half) {
            this.previous = previous;
            this.next = next;
            this.triangle = triangle;
            this.middle = middle;
            this.half = half;
        }
    }

    private static final Buttons NOW_PLAYING = new Buttons(150, 423, 27.5, 318, 15);
    private static final Buttons WIDGET = new Buttons(505.5, 697, 22, 424, 13);

    // The smallest summed RGB difference that counts as an edge of the picture.
    private static final int EDGE = 24;
    // A picture that varies less than this is a blank square, such as one still loading.
    private static final double FLAT = 6;

    /** Returns the cover on this screen (RGBA bytes starting at offset), or null when none is recognized. */
    static Cover parse(byte[] rgba, int offset) {
        if (buttons(rgba, offset, NOW_PLAYING)) {
            // The buttons are only here on this screen, so the picture needs no further check.
            return cut(rgba, offset, 531, 110, 244, 13, RANK_NOW_PLAYING);
        }
        if (!buttons(rgba, offset, WIDGET)) return null;
        // Both widgets share the buttons. Only the right one has a picture's edges around its square.
        if (outlined(rgba, offset, 579, 187, 87)) return cut(rgba, offset, 579, 187, 87, 15, RANK_WIDGET);
        if (outlined(rgba, offset, 470, 268, 77)) return cut(rgba, offset, 470, 268, 77, 14, RANK_SMALL_WIDGET);
        return null;
    }

    private static boolean buttons(byte[] rgba, int offset, Buttons at) {
        return pair(rgba, offset, at, at.previous, true) && pair(rgba, offset, at, at.next, false);
    }

    /** Whether two solid triangles start at left, pointing left or right, on a plain background. */
    private static boolean pair(byte[] rgba, int offset, Buttons at, double left, boolean pointsLeft) {
        int insideLow = 255, insideHigh = 0, outsideLow = 255, outsideHigh = 0;
        for (int triangle = 0; triangle < 2; triangle++) {
            double start = left + triangle * at.triangle;
            double tip = pointsLeft ? start : start + at.triangle;
            int toBase = pointsLeft ? 1 : -1;
            // Inside: near the middle line, at increasing distances from the tip.
            for (double along = 0.45; along < 0.9; along += 0.2) {
                for (int side = -1; side <= 1; side++) {
                    int value = lum(rgba, offset, tip + toBase * along * at.triangle,
                            at.middle + side * along * at.half * 0.55);
                    insideLow = Math.min(insideLow, value);
                    insideHigh = Math.max(insideHigh, value);
                }
            }
            // Outside: in the notches above and below the tip, and clear of the whole shape.
            for (int side = -1; side <= 1; side += 2) {
                int notch = lum(rgba, offset, tip + toBase * 0.15 * at.triangle, at.middle + side * at.half * 0.75);
                int clear = lum(rgba, offset, tip + toBase * 0.5 * at.triangle, at.middle + side * (at.half + 5));
                outsideLow = Math.min(outsideLow, Math.min(notch, clear));
                outsideHigh = Math.max(outsideHigh, Math.max(notch, clear));
            }
        }
        // Either light buttons on a darker background or dark ones on a lighter background.
        return insideHigh - insideLow <= 50 && outsideHigh - outsideLow <= 60
                && (insideLow - outsideHigh >= 70 || outsideLow - insideHigh >= 70);
    }

    /** Whether at least three sides of the square differ from what is just outside them. */
    private static boolean outlined(byte[] rgba, int offset, int left, int top, int size) {
        int sides = 0;
        for (int side = 0; side < 4; side++) {
            int edges = 0, samples = 0;
            // The rounded corners are left out.
            for (int along = 15; along < size - 15; along += 2) {
                boolean far = side >= 2;
                int inside = far ? size - 3 : 2;
                int outside = far ? size + 3 : -4;
                boolean across = (side & 1) == 0;
                int a = argb(rgba, offset, left + (across ? along : inside), top + (across ? inside : along));
                int b = argb(rgba, offset, left + (across ? along : outside), top + (across ? outside : along));
                if (difference(a, b) > EDGE) edges++;
                samples++;
            }
            if (edges * 10 >= samples * 6) sides++;
        }
        return sides >= 3;
    }

    private static int difference(int a, int b) {
        return Math.abs((a >> 16 & 0xff) - (b >> 16 & 0xff)) + Math.abs((a >> 8 & 0xff) - (b >> 8 & 0xff))
                + Math.abs((a & 0xff) - (b & 0xff));
    }

    /** Copies the square. Returns null when it is blank. */
    private static Cover cut(byte[] rgba, int offset, int left, int top, int size, int radius, int rank) {
        int[] pixels = new int[size * size];
        double sum = 0, squares = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                // CarPlay rounds the corners, and the cluster rounds them less. Stretch the picture into them,
                // so that none of the CarPlay background shows.
                double fromX = x, fromY = y;
                double cx = Math.max(radius, Math.min(size - 1 - radius, x));
                double cy = Math.max(radius, Math.min(size - 1 - radius, y));
                double distance = Math.hypot(x - cx, y - cy);
                if (distance > radius - 2) {
                    fromX = cx + (x - cx) * (radius - 2) / distance;
                    fromY = cy + (y - cy) * (radius - 2) / distance;
                }
                int color = argb(rgba, offset, left + (int) Math.round(fromX), top + (int) Math.round(fromY));
                pixels[y * size + x] = color;
                int value = color >> 8 & 0xff;
                sum += value;
                squares += value * value;
            }
        }
        double mean = sum / pixels.length;
        if (squares / pixels.length - mean * mean < FLAT * FLAT) return null;
        return new Cover(size, pixels, rank);
    }

    private static int argb(byte[] rgba, int offset, int x, int y) {
        int i = offset + (y * NavParser.FRAME_WIDTH + x) * 4;
        return 0xff000000 | (rgba[i] & 0xff) << 16 | (rgba[i + 1] & 0xff) << 8 | (rgba[i + 2] & 0xff);
    }

    private static int lum(byte[] rgba, int offset, double x, double y) {
        return NavParser.lum(rgba, offset, (int) Math.round(x), (int) Math.round(y));
    }
}
