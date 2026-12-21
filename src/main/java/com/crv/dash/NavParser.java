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
        private final Samples coarse, full;

        Gray(int width, int height, int[] pixels) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
            coarse = new Samples(pixels, 3);
            full = new Samples(pixels, 1);
        }
    }

    /** The label side of the correlation is constant across all candidate positions and frames. */
    private static final class Samples {
        final int count, sum;
        final double energy;

        Samples(int[] pixels, int step) {
            int total = 0, squares = 0;
            for (int i = 0; i < pixels.length; i += step) {
                total += pixels[i];
                squares += pixels[i] * pixels[i];
            }
            count = (pixels.length + step - 1) / step;
            sum = total;
            energy = squares - (double) sum * sum / count;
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
        static final Banner COVERED = new Banner(null, null, null, new ArrayList<Mask>(), null, false);

        /** The primary maneuver arrow, when shown on its own. */
        final Mask icon;
        /** The lane guidance strip, including dimmed lanes. */
        final Mask lanes;
        /** The distance line, or null when the banner shows only words. */
        final Mask headline;
        /** The remaining text lines, top to bottom. */
        final List<Mask> lines;
        /** The arrow and text from the full-screen next-turn footer. */
        final Mask nextTurn;
        final boolean multiView;

        Banner(Mask icon, Mask lanes, Mask headline, List<Mask> lines, Mask nextTurn, boolean multiView) {
            this.icon = icon;
            this.lanes = lanes;
            this.headline = headline;
            this.lines = lines;
            this.nextTurn = nextTurn;
            this.multiView = multiView;
        }

        /** Changes when the visible content changes, so unchanged frames do not cause a redraw. */
        int signature() {
            int hash = multiView ? 1 : 2;
            hash = mix(hash, icon);
            hash = mix(hash, lanes);
            hash = mix(hash, headline);
            for (Mask line : lines) hash = mix(hash, line);
            return mix(hash, nextTurn);
        }

        private static int mix(int hash, Mask mask) {
            if (mask == null) return hash * 31;
            hash = hash * 31 + mask.width;
            hash = hash * 31 + mask.height;
            // Coarse opacity, so small compression noise does not count as a change.
            for (int i = 0; i < mask.alpha.length; i += 3) hash = hash * 31 + ((mask.alpha[i] & 0xff) >> 6);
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
    private static final int FULL_LIMIT = 280; // allows a footer or bottom edge after three instruction lines
    // Multi-view screen: the direction card's content area, and the "arrival" pill under the map.
    private static final int MULTI_LEFT = 462;
    private static final int MULTI_RIGHT = 784;
    private static final int MULTI_TOP = 18;
    private static final int MULTI_BOTTOM = 226;

    // The cards' rounded corners, so the map showing past them is not mistaken for text.
    private static final int CORNER_RADIUS = 44;
    private static final int PRESENT = 110;
    private static final int DIM_LANE = 8;

    private final LabelSearch pill, card, tallCard;
    private final int[] histogram = new int[256];
    private int[] alpha;

    NavParser(Gray cardLabel, Gray pillLabel) {
        pill = new LabelSearch(pillLabel, 254, 290, 419, 427);
        card = new LabelSearch(cardLabel, 130, 140, 416, 426);
        tallCard = new LabelSearch(cardLabel, 130, 140, 361, 371);
    }

    /** Returns the banner in this frame (RGBA bytes starting at offset), or null when there is none. */
    synchronized Banner parse(byte[] rgba, int offset) {
        // The label is always in the same few places, so only those are searched: the multi-view pill (its
        // text shifts sideways with the width of the time), then the full screen's bottom card, which has
        // two heights (with and without "Share ETA").
        if (pill.match(rgba, offset) >= MATCH_MINIMUM) {
            if (headUnitBar(rgba, offset)) return Banner.COVERED;
            return extract(rgba, offset, MULTI_LEFT, MULTI_TOP, MULTI_RIGHT, MULTI_BOTTOM, true, -1);
        }
        if (card.match(rgba, offset) >= MATCH_MINIMUM || tallCard.match(rgba, offset) >= MATCH_MINIMUM) {
            if (headUnitBar(rgba, offset)) return Banner.COVERED;
            int edge = cardEdge(rgba, offset, 90, FULL_LIMIT);
            if (edge < 0) return null;
            int footerBottom = footerBottom(rgba, offset, edge);
            int bottom = footerBottom >= 0 ? footerBottom : edge;
            return extract(rgba, offset, FULL_LEFT, FULL_TOP, FULL_RIGHT, bottom - 4, false,
                    footerBottom >= 0 ? edge : -1);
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

    /** Reuse only the label score when every brightness in its search window is unchanged. The
     * maneuver, distance and factory bar are elsewhere on the screen and still checked each time. */
    private static final class LabelSearch {
        private final Gray label;
        private final int left, top, width, height;
        private final int[] window;
        private double score;

        LabelSearch(Gray label, int fromX, int toX, int fromY, int toY) {
            this.label = label;
            left = fromX;
            top = fromY;
            width = toX - fromX + label.width;
            height = toY - fromY + label.height;
            window = new int[width * height];
        }

        double match(byte[] rgba, int offset) {
            boolean changed = false;
            int i = 0;
            for (int y = top; y < top + height; y++) {
                for (int x = left; x < left + width; x++) {
                    int value = lum(rgba, offset, x, y);
                    if (value != window[i]) changed = true;
                    window[i++] = value;
                }
            }
            if (changed) score = search(window, width, height, label);
            return score; // An all-black first window has a score of zero.
        }
    }

    static double match(byte[] rgba, int offset, Gray label, int fromX, int toX, int fromY, int toY) {
        return new LabelSearch(label, fromX, toX, fromY, toY).match(rgba, offset);
    }

    /** Best normalized correlation, ignoring the sign so dark text on a light card matches too. */
    private static double search(int[] window, int width, int height, Gray label) {
        int low = 255, high = 0;
        for (int value : window) {
            if (value < low) low = value;
            if (value > high) high = value;
            if (high - low >= 50) break;
        }
        if (high - low < 50) return 0; // No candidate can have enough contrast.
        double best = 0;
        for (int y = 0; y <= height - label.height; y++) {
            for (int x = 0; x <= width - label.width; x++) {
                int origin = y * width + x;
                if (correlation(window, origin, width, label, 3) < 0.5) continue;
                double score = correlation(window, origin, width, label, 1);
                if (score > best) best = score;
                if (best >= 0.95) return best;
            }
        }
        return best;
    }

    private static double correlation(int[] window, int origin, int stride, Gray label, int step) {
        // At most 210 x 42 samples (the Jam header), each product at most 255 * 255.
        int sum = 0, squares = 0, products = 0;
        int low = 255;
        int high = 0;
        // Keep the sampling step continuous across row boundaries, even for widths not divisible by three.
        int i = 0;
        for (int end = label.width; end <= label.pixels.length; end += label.width) {
            for (; i < end; i += step) {
                int value = window[origin + i];
                sum += value;
                squares += value * value;
                products += value * label.pixels[i];
                if (value < low) low = value;
                if (value > high) high = value;
            }
            origin += stride - label.width;
        }
        if (high - low < 50) return 0; // flat area, no text here
        Samples samples = step == 3 ? label.coarse : label.full;
        double energy = squares - (double) sum * sum / samples.count;
        if (energy <= 0 || samples.energy <= 0) return 0;
        double cross = products - (double) sum * samples.sum / samples.count;
        return Math.abs(cross) / Math.sqrt(energy * samples.energy);
    }

    /** Finds the horizontal transition to the map or next-turn footer in full-screen Maps. */
    private static int cardEdge(byte[] rgba, int offset, int fromY, int toY) {
        // The lower edge is straight between the rounded corners. Sample that span below the arrow
        // and distance. A map label or a glyph affects fewer samples than an edge across the card.
        int stride = FRAME_WIDTH * 4;
        for (int y = fromY; y < toY; y++) {
            int edgeSamples = 0;
            for (int x = FULL_LEFT + 35; x <= FULL_RIGHT - 35; x += 10) {
                int below = offset + y * stride + x * 4;
                int above = below - 3 * stride;
                // Compare RGB so we can see the edge even when card and map have similar brightness.
                // Check a wider span too, since the fill persists beyond a glyph's thin stroke.
                if (colorStep(rgba, above, below, 5)
                        && colorStep(rgba, above - 2 * stride, below + 2 * stride, 5)) edgeSamples++;
            }
            if (edgeSamples >= 20) return y;
        }
        return -1; // An unbounded crop can include the map's street and business labels.
    }

    /** A footer continues the same card below the divider and has its own lower edge. */
    private static int footerBottom(byte[] rgba, int offset, int divider) {
        // At a divider, both straight sides continue below the change in fill. At a rounded bottom,
        // the outer padding is already part of the map. Check two rows to avoid a crossing road.
        for (int y = divider + 7; y <= divider + 13; y += 6) {
            int row = offset + y * FRAME_WIDTH * 4;
            if (!colorStep(rgba, row + 100 * 4, row + 115 * 4, 5)
                    || !colorStep(rgba, row + 432 * 4, row + 448 * 4, 5)) return -1;
        }
        // The footer is about 50 pixels high, with extra room when its text wraps.
        return cardEdge(rgba, offset, divider + 41, Math.min(divider + 92, 350));
    }

    private static boolean colorStep(byte[] rgba, int a, int b, int minimum) {
        return Math.abs((rgba[a] & 0xff) - (rgba[b] & 0xff)) >= minimum
                || Math.abs((rgba[a + 1] & 0xff) - (rgba[b + 1] & 0xff)) >= minimum
                || Math.abs((rgba[a + 2] & 0xff) - (rgba[b + 2] & 0xff)) >= minimum;
    }

    private Banner extract(byte[] rgba, int offset, int left, int top, int right, int bottom,
            boolean multiView, int footerTop) {
        int width = right - left;
        int height = bottom - top;
        // Every pixel in the active rectangle is overwritten. Only the small, copied masks escape parse().
        if (alpha == null || alpha.length < width * height) alpha = new int[width * height];
        Box card = multiView ? new Box(452, 9, 792, 236) : new Box(104, 9, 444, bottom + 4);
        boolean lightCard = lightBackground(rgba, offset, left, right, top + 5);
        boolean lightFooter = footerTop >= 0 && lightBackground(rgba, offset, left, right, footerTop + 7);
        for (int y = 0; y < height; y++) {
            // Determine polarity from blank padding. A wide line can put more ink than background
            // in a row, so sample the darker quarter for white text and the lighter quarter for dark text.
            boolean light = footerTop >= 0 && top + y >= footerTop ? lightFooter : lightCard;
            int rank = light ? width * 3 / 4 : width / 4;
            java.util.Arrays.fill(histogram, 0);
            int row = y * width;
            for (int x = 0; x < width; x++) {
                int value = lum(rgba, offset, left + x, top + y);
                histogram[value]++;
                alpha[row + x] = value;
            }
            int background = 0;
            for (int seen = 0; background < 255; background++) {
                seen += histogram[background];
                if (seen >= rank) break;
            }
            int range = Math.max(70, (light ? background - 20 : 235 - background) - 25);
            for (int x = 0; x < width; x++) {
                int difference = alpha[row + x] - background;
                if (light) difference = -difference;
                alpha[row + x] = difference <= 25 || outsideCorner(card, left + x, top + y)
                        ? 0 : Math.min(255, (difference - 25) * 255 / range);
            }
        }

        int primaryEnd = footerTop < 0 ? height : footerTop - top - 4;
        List<Box> bands = rows(alpha, width, new Box(0, 0, width, primaryEnd));
        if (bands.isEmpty()) return null;

        Mask lanes = multiView ? null : laneStrip(alpha, width, height, bands, left, top);
        Box icon = null;
        List<Box> text = new ArrayList<Box>();
        for (int i = lanes == null ? 0 : 1; i < bands.size(); i++) {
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

        if (icon == null && multiView) {
            // A long instruction wraps to three lines, and the arrow, centered beside them, then starts below
            // the distance. The distance is a row of its own and the arrow joins the lines next to it, so look
            // for the arrow in the card as a whole.
            Box all = trim(alpha, width, new Box(0, 0, width, height));
            Box first = all == null ? null : firstColumnGroup(alpha, width, all, 10);
            if (first != null && isArrow(alpha, width, first)) {
                Box after = trim(alpha, width, new Box(first.right, 0, width, height));
                if (after != null) {
                    icon = first;
                    text = rows(alpha, width, after);
                }
            }
        }

        // A wrapped road shield can occupy a short row by itself at the left edge of the instruction.
        // The rerouting spinner sits in the middle of the card.
        List<Box> kept = new ArrayList<Box>();
        for (Box line : text) {
            if (isTextLine(line) || (!multiView && isWrappedShield(line, kept))) {
                kept.add(line);
            }
        }
        if (kept.isEmpty() || kept.size() > 4) return null; // no words, or not a direction card

        Box headline = null;
        if (lanes != null) {
            headline = kept.get(0); // lane guidance puts the distance on its own row below the arrows
        } else if (kept.size() >= 2 && icon != null) {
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
        for (Box line : kept) lines.add(cut(alpha, width, height, line, left, top));
        Mask nextTurn = footerTop < 0 ? null : nextTurn(alpha, width, height, left, top, footerTop);
        return new Banner(icon == null ? null : cut(alpha, width, height, icon, left, top), lanes,
                headline == null ? null : cut(alpha, width, height, headline, left, top), lines, nextTurn, multiView);
    }

    private static boolean lightBackground(byte[] rgba, int offset, int left, int right, int y) {
        int light = 0;
        int samples = 0;
        for (int x = left + 35; x <= right - 35; x += 10) {
            if (lum(rgba, offset, x, y) > 150) light++;
            samples++;
        }
        return light * 2 > samples;
    }

    private static boolean isTextLine(Box line) {
        return line.height() >= 12 && line.width() >= 20 && line.width() * 2 > line.height() * 3;
    }

    private static boolean isWrappedShield(Box line, List<Box> kept) {
        return !kept.isEmpty() && line.left < 35 && line.width() >= 20 && line.height() >= 18
                && line.height() <= 38 && kept.get(kept.size() - 1).left < 35;
    }

    private static Mask laneStrip(int[] alpha, int width, int height, List<Box> bands, int left, int top) {
        if (bands.size() < 3) return null;
        Box arrows = bands.get(0);
        Box distance = bands.get(1);
        // On the full screen, a lane strip has a left-aligned distance around y = 100, then the street.
        // The ordinary card puts the distance beside its arrow and starts the street around y = 120.
        if (arrows.top + top > 54 || arrows.bottom + top > 92 || distance.top + top < 93
                || distance.top + top > 114 || distance.left > 45 || !isTextLine(distance)) return null;
        Box strip = new Box(0, Math.max(0, arrows.top - 4), width, Math.min(distance.top, arrows.bottom + 5));
        Box visible = trim(alpha, width, strip, DIM_LANE);
        if (visible == null) return null;
        Mask mask = cut(alpha, width, height, visible, left, top);
        // Lift the dim arrows enough to see on the black cluster while keeping the chosen lanes brighter.
        for (int i = 0; i < mask.alpha.length; i++) {
            int value = mask.alpha[i] & 0xff;
            mask.alpha[i] = value <= DIM_LANE ? 0 : (byte) Math.round(Math.sqrt(value * 255));
        }
        return mask;
    }

    private static Mask nextTurn(int[] alpha, int width, int height, int left, int top, int footerTop) {
        Box footer = trim(alpha, width, new Box(0, footerTop - top + 5, width, height));
        if (footer == null || footer.height() > 72) return null;
        Box arrow = firstColumnGroup(alpha, width, footer, 8);
        if (arrow == null || arrow.left > 60 || arrow.width() < 13 || arrow.width() > 45
                || arrow.height() < 16 || arrow.height() > 40) return null;
        Box words = trim(alpha, width, new Box(arrow.right, footer.top, footer.right, footer.bottom));
        if (words == null || words.width() < 40 || words.height() < 12) return null;
        return cut(alpha, width, height, footer, left, top);
    }

    /**
     * True for a tall, narrow group at the left that is one solid piece. Two stacked words are not: there is an
     * empty gap between their rows.
     */
    private static boolean isArrow(int[] alpha, int stride, Box group) {
        return group.height() >= 36 && group.width() >= 18 && group.width() <= 90 && group.left < 70
                && rows(alpha, stride, group).size() == 1;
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
                    if (alpha[y * stride + x] > PRESENT && ++ink == 2) break;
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
        return trim(alpha, stride, area, PRESENT);
    }

    private static Box trim(int[] alpha, int stride, Box area, int threshold) {
        int left = area.right;
        int right = area.left;
        int top = area.bottom;
        int bottom = area.top;
        for (int y = area.top; y < area.bottom; y++) {
            for (int x = area.left; x < area.right; x++) {
                if (alpha[y * stride + x] <= threshold) continue;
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

    private static Mask cut(int[] alpha, int stride, int rows, Box box, int originX, int originY) {
        // One pixel of margin keeps the soft edges, which fall below the ink threshold.
        int left = Math.max(0, box.left - 1);
        int top = Math.max(0, box.top - 1);
        int right = Math.min(stride, box.right + 1);
        int bottom = Math.min(rows, box.bottom + 1);
        int width = right - left;
        int height = bottom - top;
        byte[] copy = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) copy[y * width + x] = (byte) alpha[(top + y) * stride + left + x];
        }
        return new Mask(width, height, copy, originX + left, originY + top);
    }
}
