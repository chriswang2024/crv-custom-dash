package com.crv.dash;

import java.util.Arrays;
import java.util.Random;

/** Checks the Jam row independently of Spotify's session copy. */
public final class JamParserTest {
    private static final int RGBA_OFFSET = 12;
    private static final int MODULES = 25;
    private static final NavParser.Gray HEADING = heading();

    public static void main(String[] args) {
        JamParser parser = new JamParser(HEADING);
        boolean[] modules = modules();
        for (int shift : new int[] {0, -96}) {
            byte[] frame = new byte[RGBA_OFFSET + NavParser.FRAME_WIDTH * NavParser.FRAME_HEIGHT * 4];
            drawHeading(frame, shift);
            check(parser.parse(frame, RGBA_OFFSET) == null, "Heading without a QR");
            drawCode(frame, shift, modules);
            expectCode(parser, frame, shift, modules);

            // Change both lines under the heading without changing the code.
            fill(frame, 238 + shift, 112, 273, 20, 192);
            fill(frame, 238 + shift, 154, 188, 15, 148);
            expectCode(parser, frame, shift, modules);

            fill(frame, 344 + shift, 23, HEADING.width, HEADING.height, 0);
            check(parser.parse(frame, RGBA_OFFSET) == null, "QR on another CarPlay screen");
        }
        System.out.println("Spotify Jam QR checks passed.");
    }

    private static void expectCode(JamParser parser, byte[] frame, int shift, boolean[] modules) {
        JamParser.Code code = parser.parse(frame, RGBA_OFFSET);
        check(code != null && code.rowOffset == shift && Arrays.equals(modules, code.dark),
                "The Jam code should be read regardless of the text in its row");
        check(code.contains(142 + shift, 136) && code.contains(625 + shift, 164)
                && !code.contains(625 + shift, 50), "Only the active row should accept taps");
    }

    private static NavParser.Gray heading() {
        Random random = new Random(42);
        int[] pixels = new int[96];
        for (int i = 0; i < pixels.length; i++) pixels[i] = random.nextBoolean() ? 245 : 35;
        return new NavParser.Gray(16, 6, pixels);
    }

    private static boolean[] modules() {
        boolean[] modules = new boolean[MODULES * MODULES];
        Random random = new Random(22);
        for (int i = 0; i < modules.length; i++) modules[i] = random.nextBoolean();
        finder(modules, 0, 0);
        finder(modules, MODULES - 7, 0);
        finder(modules, 0, MODULES - 7);
        return modules;
    }

    private static void finder(boolean[] modules, int left, int top) {
        for (int y = 0; y < 7; y++) {
            for (int x = 0; x < 7; x++) {
                int ring = Math.max(Math.abs(x - 3), Math.abs(y - 3));
                modules[(top + y) * MODULES + left + x] = ring != 2;
            }
        }
    }

    private static void drawHeading(byte[] frame, int shift) {
        for (int y = 0; y < HEADING.height; y++) {
            for (int x = 0; x < HEADING.width; x++) {
                pixel(frame, 344 + shift + x, 23 + y, HEADING.pixels[y * HEADING.width + x]);
            }
        }
    }

    private static void drawCode(byte[] frame, int shift, boolean[] modules) {
        for (int y = 0; y < 80; y++) {
            for (int x = 0; x < 80; x++) {
                int bit = (y * MODULES / 80) * MODULES + x * MODULES / 80;
                pixel(frame, 139 + shift + x, 102 + y, modules[bit] ? 0 : 255);
            }
        }
    }

    private static void fill(byte[] frame, int left, int top, int width, int height, int luma) {
        for (int y = top; y < top + height; y++) {
            for (int x = left; x < left + width; x++) pixel(frame, x, y, luma);
        }
    }

    private static void pixel(byte[] frame, int x, int y, int luma) {
        int at = RGBA_OFFSET + (y * NavParser.FRAME_WIDTH + x) * 4;
        frame[at] = frame[at + 1] = frame[at + 2] = (byte) luma;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
