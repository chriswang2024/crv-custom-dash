package com.crv.dash;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the Apple Maps direction banner in an 800 x 480 CarPlay frame and cuts out its arrow and text.
 *
 * Nothing is recognized or read. The white pixels of the arrow, the distance and the street name are
 * copied as they are and redrawn on the cluster, so any maneuver CarPlay can show works, and a street
 * name cannot be misread.
 *
 * Two CarPlay screens are supported: the full Maps screen (banner at the top left) and the multi-view
 * screen (direction card at the top right). A banner is only reported while the word "arrival" is also
 * on screen, which Maps shows for as long as a route is active. That keeps other cards, such as calendar
 * or destination suggestions, off the cluster.
 *
 * The head unit draws its own bar (song title and clock) over the top of CarPlay after a track change. It
 * can hide part of the directions on either screen, so while it is up they are reported as covered rather
 * than read.
 *
 * This class has no Android dependencies, so it can be tested on a computer against screenshots.
 */
final class NavParser {
    static final int FRAME_WIDTH = 800;
    static final int FRAME_HEIGHT = 480;

    /** Lower values accept weaker matches of the "arrival" label. */
    static final double MATCH_MINIMUM = 0.72;

    /** A grayscale image: brightness values 0..255, row by row. */
    static final class Gray {
        final int width;
        final int height;
        final int[] pixels;

        Gray(int width, int height, int[] pixels) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
        }
    }

    /** One cut-out piece: an opacity map (0..255) to be painted white. */
    static final class Mask {
        final int width;
        final int height;
        final byte[] alpha;
        /** Position in the CarPlay frame, for diagnostics and layout decisions. */
        final int left;
        final int top;

        Mask(int width, int height, byte[] alpha, int left, int top) {
            this.width = width;
            this.height = height;
            this.alpha = alpha;
            this.left = left;
            this.top = top;
        }
    }

    static final class Banner {
        /** A route is showing, but the head unit's bar hides part of the banner. */
        static final Banner COVERED = new Banner(null, null, new ArrayList<Mask>(), false);

        /** The arrow, or null when the banner has none (for example "Rerouting..."). */
        final Mask icon;
        /** The distance line, or null when the banner shows only words. */
        final Mask headline;
        /** The remaining text lines, top to bottom. */
        final List<Mask> lines;
        final boolean multiView;

        Banner(Mask icon, Mask headline, List<Mask> lines, boolean multiView) {
            this.icon = icon;
            this.headline = headline;
            this.lines = lines;
            this.multiView = multiView;
        }

        /** Changes when the visible content changes, so unchanged frames do not cause a redraw. */
        int signature() {
            int hash = multiView ? 1 : 2;
            hash = mix(hash, icon);
            hash = mix(hash, headline);
            for (Mask line : lines) hash = mix(hash, line);
            return hash;
        }

        private static int mix(int hash, Mask mask) {
            if (mask == null) return hash * 31;
            hash = hash * 31 + mask.width;
            hash = hash * 31 + mask.height;
            // Coarse opacity, so small compression noise does not count as a change.
            for (int i = 0; i < mask.alpha.length; i += 3) hash = hash * 31 + ((mask.alpha[i] & 0xff) >> 7);
            return hash;
        }
    }

    /** A pixel rectangle; right and bottom are exclusive. */
    private static final class Box {
        final int left;
        final int top;
        final int right;
        final int bottom;

        Box(int left, int top, int right, int bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        int width() {
            return right - left;
        }

        int height() {
            return bottom - top;
        }
    }

    // Full Maps screen: the banner's content area, and where the "arrival" label can be.
    private static final int FULL_LEFT = 114;
    private static final int FULL_RIGHT = 434;
    private static final int FULL_TOP = 14;
    private static final int FULL_LIMIT = 240;
    // Multi-view screen: the direction card's content area, and the "arrival" pill under the map.
    private static final int MULTI_LEFT = 462;
    private static final int MULTI_RIGHT = 784;
    private static final int MULTI_TOP = 18;
    private static final int MULTI_BOTTOM = 226;

    // The cards' rounded corners, so the map showing past them is not mistaken for text.
    private static final int CORNER_RADIUS = 44;
    private static final int PRESENT = 110;

    private final Gray cardLabel;
    private final Gray pillLabel;

    NavParser(Gray cardLabel, Gray pillLabel) {
        this.cardLabel = cardLabel;
        this.pillLabel = pillLabel;
    }

    /** Returns the banner in this frame (RGBA bytes starting at offset), or null when there is none. */
    Banner parse(byte[] rgba, int offset) {
        // The label is always in the same few places, so only those are searched: the multi-view pill (its
        // text shifts sideways with the width of the time), then the full screen's bottom card, which has
        // two heights (with and without "Share ETA").
        if (match(rgba, offset, pillLabel, 254, 290, 419, 427) >= MATCH_MINIMUM) {
            if (headUnitBar(rgba, offset)) return Banner.COVERED;
            return extract(rgba, offset, MULTI_LEFT, MULTI_TOP, MULTI_RIGHT, MULTI_BOTTOM, true);
        }
        if (match(rgba, offset, cardLabel, 130, 140, 416, 426) >= MATCH_MINIMUM
                || match(rgba, offset, cardLabel, 130, 140, 361, 371) >= MATCH_MINIMUM) {
            if (headUnitBar(rgba, offset)) return Banner.COVERED;
            int bottom = cardBottom(rgba, offset);
            if (bottom - FULL_TOP < 60) return null;
            return extract(rgba, offset, FULL_LEFT, FULL_TOP, FULL_RIGHT, bottom, false);
        }
        return null;
    }

    /**
     * True when the head unit's bar is over the screen. The bar ends in a thin line at y = 58 across the
     * whole width, with a flat dark strip on either side of it. CarPlay draws nothing like that.
     */
    static boolean headUnitBar(byte[] rgba, int offset) {
        int above = flatRow(rgba, offset, 56);
        int line = flatRow(rgba, offset, 58);
        int below = flatRow(rgba, offset, 62);
        return above >= 0 && line >= 0 && below >= 0 && line - above >= 40 && line - below >= 40;
    }

    /** The brightness of a row if it is the same all the way across the screen, otherwise -1. */
    private static int flatRow(byte[] rgba, int offset, int y) {
        int low = 255;
        int high = 0;
        for (int x = 90; x <= 720; x += 45) {
            int value = lum(rgba, offset, x, y);
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        return high - low <= 8 ? (low + high) / 2 : -1;
    }

    static int lum(byte[] rgba, int offset, int x, int y) {
        int i = offset + (y * FRAME_WIDTH + x) * 4;
        return ((rgba[i] & 0xff) * 77 + (rgba[i + 1] & 0xff) * 150 + (rgba[i + 2] & 0xff) * 29) >> 8;
    }

    /**
     * Best normalized correlation of the label over a range of top-left positions. The sign is ignored, so
     * dark text on a light card matches too. Positions are first screened on every third pixel.
     */
    double match(byte[] rgba, int offset, Gray label, int fromX, int toX, int fromY, int toY) {
        int windowWidth = toX - fromX + label.width;
        int windowHeight = toY - fromY + label.height;
        int[] window = new int[windowWidth * windowHeight];
        for (int y = 0; y < windowHeight; y++) {
            for (int x = 0; x < windowWidth; x++) {
                window[y * windowWidth + x] = lum(rgba, offset, fromX + x, fromY + y);
            }
        }

        double best = 0;
        for (int y = 0; y <= toY - fromY; y++) {
            for (int x = 0; x <= toX - fromX; x++) {
                int origin = y * windowWidth + x;
                if (correlation(window, origin, windowWidth, label, 3) < 0.5) continue;
                double score = correlation(window, origin, windowWidth, label, 1);
                if (score > best) best = score;
                if (best >= 0.95) return best;
            }
        }
        return best;
    }

    private static double correlation(int[] window, int origin, int stride, Gray label, int step) {
        long count = 0;
        long sum = 0;
        long squares = 0;
        long labelSum = 0;
        long labelSquares = 0;
        long products = 0;
        int low = 255;
        int high = 0;
        int row = 0;
        int column = 0;
        for (int i = 0; i < label.pixels.length; i += step) {
            column = i % label.width;
            row = i / label.width;
            int value = window[origin + row * stride + column];
            int expected = label.pixels[i];
            count++;
            sum += value;
            squares += value * value;
            labelSum += expected;
            labelSquares += expected * expected;
            products += value * expected;
            if (value < low) low = value;
            if (value > high) high = value;
        }
        if (high - low < 50) return 0; // flat area, no text here
        double energy = squares - (double) sum * sum / count;
        double labelEnergy = labelSquares - (double) labelSum * labelSum / count;
        if (energy <= 0 || labelEnergy <= 0) return 0;
        double cross = products - (double) sum * labelSum / count;
        return Math.abs(cross) / Math.sqrt(energy * labelEnergy);
    }

    /**
     * The full screen's banner ends where the "next turn" row or the map begins. Follow the empty left
     * padding downward until its brightness steps sharply.
     */
    private int cardBottom(byte[] rgba, int offset) {
        for (int y = 34; y < FULL_LIMIT; y++) {
            if (Math.abs(padding(rgba, offset, y) - padding(rgba, offset, y - 3)) > 13) return y - 4;
        }
        return FULL_LIMIT;
    }

    private int padding(byte[] rgba, int offset, int y) {
        int sum = 0;
        for (int x = 113; x < 119; x++) sum += lum(rgba, offset, x, y);
        return sum / 6;
    }

    private Banner extract(byte[] rgba, int offset, int left, int top, int right, int bottom,
            boolean multiView) {
        int width = right - left;
        int height = bottom - top;
        int[] alpha = new int[width * height];
        int[] histogram = new int[256];
        for (int y = 0; y < height; y++) {
            // The card's own color, per row: most of a row is background. Cards are tinted and graded.
            java.util.Arrays.fill(histogram, 0);
            for (int x = 0; x < width; x++) histogram[lum(rgba, offset, left + x, top + y)]++;
            int background = 0;
            for (int seen = 0; background < 255; background++) {
                seen += histogram[background];
                if (seen * 2 >= width) break;
            }
            boolean light = background > 150; // a day-mode card with dark text
            int range = Math.max(70, (light ? background - 20 : 235 - background) - 25);
            for (int x = 0; x < width; x++) {
                int difference = lum(rgba, offset, left + x, top + y) - background;
                if (light) difference = -difference;
                int value = (difference - 25) * 255 / range;
                alpha[y * width + x] = value < 0 ? 0 : Math.min(255, value);
            }
        }

        Box card = multiView ? new Box(452, 9, 792, 236) : new Box(104, 9, 444, bottom + 4);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (outsideCorner(card, left + x, top + y)) alpha[y * width + x] = 0;
            }
        }

        List<Box> bands = rows(alpha, width, new Box(0, 0, width, height));
        if (bands.isEmpty()) return null;

        Box icon = null;
        List<Box> text = new ArrayList<Box>();
        for (int i = 0; i < bands.size(); i++) {
            Box band = bands.get(i);
            Box rest = band;
            if (icon == null && i == 0) {
                // An arrow is a tall, narrow group at the left with a clear gap before whatever follows.
                Box first = firstColumnGroup(alpha, width, band, 10);
                if (first != null && first.height() >= 36 && first.width() >= 18 && first.width() <= 90
                        && first.left < 70) {
                    Box after = trim(alpha, width, new Box(first.right, band.top, band.right, band.bottom));
                    if (after != null) {
                        icon = first;
                        rest = after;
                    }
                }
            }
            if (rest == band) {
                text.add(band);
            } else {
                text.addAll(rows(alpha, width, rest));
            }
        }

        // Drop specks and the rerouting spinner, which is small and roughly square.
        List<Box> kept = new ArrayList<Box>();
        for (Box line : text) {
            if (line.height() >= 12 && line.width() >= 20 && line.width() * 2 > line.height() * 3) {
                kept.add(line);
            }
        }
        if (kept.isEmpty() || kept.size() > 4) return null; // no words, or not a direction card

        Box headline = null;
        if (kept.size() >= 2 && icon != null) {
            Box first = kept.get(0);
            if (multiView) {
                // The distance is bold and the street is not.
                if (strokeWidth(alpha, width, first) > strokeWidth(alpha, width, kept.get(1)) * 1.15) {
                    headline = first;
                }
            } else if (first.left > 140) {
                headline = first; // the full screen puts the distance at the banner's right edge
            }
        } else if (kept.size() == 1 && icon != null && !multiView && kept.get(0).left > 140) {
            headline = kept.get(0);
        }
        if (headline != null) kept.remove(headline);

        List<Mask> lines = new ArrayList<Mask>();
        for (Box line : kept) lines.add(cut(alpha, width, line, left, top));
        return new Banner(icon == null ? null : cut(alpha, width, icon, left, top),
                headline == null ? null : cut(alpha, width, headline, left, top), lines, multiView);
    }

    /** True for a pixel in a corner of the card's bounds that the rounded card does not cover. */
    private static boolean outsideCorner(Box card, int x, int y) {
        int dx = Math.max(card.left + CORNER_RADIUS - x, x - (card.right - 1 - CORNER_RADIUS));
        int dy = Math.max(card.top + CORNER_RADIUS - y, y - (card.bottom - 1 - CORNER_RADIUS));
        int inside = CORNER_RADIUS - 4;
        return dx > 0 && dy > 0 && dx * dx + dy * dy > inside * inside;
    }

    /** Splits an area into groups of rows that contain ink, separated by at least a few empty rows. */
    private static List<Box> rows(int[] alpha, int stride, Box area) {
        List<Box> result = new ArrayList<Box>();
        int start = -1;
        int end = -1;
        for (int y = area.top; y <= area.bottom; y++) {
            int ink = 0;
            if (y < area.bottom) {
                for (int x = area.left; x < area.right; x++) {
                    if (alpha[y * stride + x] > PRESENT) ink++;
                }
            }
            if (ink >= 2) {
                if (start < 0) start = y;
                end = y + 1;
            } else if (start >= 0 && (y - end >= 3 || y == area.bottom)) {
                if (end - start >= 8) {
                    Box box = trim(alpha, stride, new Box(area.left, start, area.right, end));
                    if (box != null) result.add(box);
                }
                start = -1;
            }
        }
        return result;
    }

    /** The leftmost run of inked columns in an area, ending at the first gap of at least {@code gap}. */
    private static Box firstColumnGroup(int[] alpha, int stride, Box area, int gap) {
        int start = -1;
        int end = -1;
        for (int x = area.left; x < area.right; x++) {
            boolean ink = false;
            for (int y = area.top; y < area.bottom && !ink; y++) ink = alpha[y * stride + x] > PRESENT;
            if (ink) {
                if (start < 0) start = x;
                end = x + 1;
            } else if (start >= 0 && x - end >= gap) {
                break;
            }
        }
        return start < 0 ? null : trim(alpha, stride, new Box(start, area.top, end, area.bottom));
    }

    /** Shrinks an area to its inked pixels, or returns null when there are none. */
    private static Box trim(int[] alpha, int stride, Box area) {
        int left = area.right;
        int right = area.left;
        int top = area.bottom;
        int bottom = area.top;
        for (int y = area.top; y < area.bottom; y++) {
            for (int x = area.left; x < area.right; x++) {
                if (alpha[y * stride + x] <= PRESENT) continue;
                left = Math.min(left, x);
                right = Math.max(right, x + 1);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y + 1);
            }
        }
        return right <= left ? null : new Box(left, top, right, bottom);
    }

    /** Average length of the horizontal ink runs. Bold text has longer runs. */
    private static double strokeWidth(int[] alpha, int stride, Box area) {
        int ink = 0;
        int runs = 0;
        for (int y = area.top; y < area.bottom; y++) {
            boolean inside = false;
            for (int x = area.left; x < area.right; x++) {
                boolean set = alpha[y * stride + x] > 140;
                if (set) {
                    ink++;
                    if (!inside) runs++;
                }
                inside = set;
            }
        }
        return runs == 0 ? 0 : (double) ink / runs;
    }

    private static Mask cut(int[] alpha, int stride, Box box, int originX, int originY) {
        // One pixel of margin keeps the soft edges, which fall below the ink threshold.
        int left = Math.max(0, box.left - 1);
        int top = Math.max(0, box.top - 1);
        int right = Math.min(stride, box.right + 1);
        int bottom = Math.min(alpha.length / stride, box.bottom + 1);
        int width = right - left;
        int height = bottom - top;
        byte[] copy = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) copy[y * width + x] = (byte) alpha[(top + y) * stride + left + x];
        }
        return new Mask(width, height, copy, originX + left, originY + top);
    }
}
