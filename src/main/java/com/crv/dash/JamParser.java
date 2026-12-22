package com.crv.dash;

/** Reads the live QR modules from Spotify's Queue & Jam row on the 800 × 480 CarPlay display. */
final class JamParser {
    static final int ROW_LEFT = 136, ROW_TOP = 86, ROW_RIGHT = 714, ROW_BOTTOM = 197;
    private static final int DOCK_WIDTH = 96;
    private static final int CODE_LEFT = 139, CODE_TOP = 102;
    static final int CODE_SIZE = 80;
    // The page title starts at HEADER_LEFT when no mini player is at the top right. With the mini player there, the
    // title starts further left and is cut short ("Queue &…"), so a second label reads that form within the search range.
    private static final int HEADER_LEFT = 344, HEADER_TOP = 23;
    private static final int HEADER_SEARCH_LEFT = 160;
    private static final double HEADER_MATCH = 0.84;

    static final class Code {
        final int rowOffset;
        final int size;
        final boolean[] dark;

        Code(int rowOffset, int size, boolean[] dark) {
            this.rowOffset = rowOffset;
            this.size = size;
            this.dark = dark;
        }

        boolean contains(int x, int y) {
            return inRow(x, y, rowOffset);
        }

        int sourceCenterX() {
            return CODE_LEFT + rowOffset + CODE_SIZE / 2;
        }

        int sourceCenterY() {
            return CODE_TOP + CODE_SIZE / 2;
        }
    }

    private final NavParser.Gray queueHeader, truncatedHeader;

    JamParser(NavParser.Gray queueHeader, NavParser.Gray truncatedHeader) {
        this.queueHeader = queueHeader;
        this.truncatedHeader = truncatedHeader;
    }

    static boolean inEitherRow(int x, int y) {
        return inRow(x, y, 0) || inRow(x, y, -DOCK_WIDTH);
    }

    private static boolean inRow(int x, int y, int shift) {
        return x >= ROW_LEFT + shift && x < ROW_RIGHT + shift && y >= ROW_TOP && y < ROW_BOTTOM;
    }

    Code parse(byte[] frame, int start) {
        Code leftDock = parse(frame, start, 0);
        return leftDock != null ? leftDock : parse(frame, start, -DOCK_WIDTH);
    }

    private Code parse(byte[] frame, int start, int shift) {
        // Check the code before matching the page heading. The row's title and participant status can change.
        for (int size = 21; size <= 53; size += 4) {
            int farFinder = size - 7;
            if (!finder(frame, start, shift, size, 0, 0)
                    || !finder(frame, start, shift, size, farFinder, 0)
                    || !finder(frame, start, shift, size, 0, farFinder)) continue;
            if (headingScore(frame, start, shift) < HEADER_MATCH) return null;
            boolean[] dark = new boolean[size * size];
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) dark[y * size + x] = dark(frame, start, shift, size, x, y);
            }
            return new Code(shift, size, dark);
        }
        return null;
    }

    private double headingScore(byte[] frame, int start, int shift) {
        int fromX = HEADER_LEFT + shift - HEADER_SEARCH_LEFT, toX = HEADER_LEFT + shift + 2;
        int fromY = HEADER_TOP - 2, toY = HEADER_TOP + 2;
        double title = NavParser.match(frame, start, queueHeader, fromX, toX, fromY, toY);
        if (title >= HEADER_MATCH) return title;
        return Math.max(title, NavParser.match(frame, start, truncatedHeader, fromX, toX, fromY, toY));
    }

    private static boolean finder(byte[] frame, int start, int shift, int size, int left, int top) {
        for (int y = 0; y < 7; y++) {
            for (int x = 0; x < 7; x++) {
                int ring = Math.max(Math.abs(x - 3), Math.abs(y - 3));
                if (dark(frame, start, shift, size, left + x, top + y) != (ring != 2)) return false;
            }
        }
        return true;
    }

    private static boolean dark(byte[] frame, int start, int shift, int size, int x, int y) {
        int screenX = CODE_LEFT + shift + (2 * x + 1) * CODE_SIZE / (2 * size);
        int screenY = CODE_TOP + (2 * y + 1) * CODE_SIZE / (2 * size);
        return NavParser.lum(frame, start, screenX, screenY) < 128;
    }
}
