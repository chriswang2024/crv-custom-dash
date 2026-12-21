package com.crv.dash;

import java.util.Random;

/** Offline regression checks for the full-screen Apple Maps banner. */
public final class NavParserTest {
    private static final int HEADER = 12;
    private static final int CARD = 0x3a435f;
    // The card and map have the same grayscale brightness.
    private static final int MAP = 0x31485a;
    private static final int WHITE = 0xffffff;
    private static final int FOOTER = 0x596572;
    private static final int TEXT_TOP = 122;
    private static final NavParser.Gray ARRIVAL = arrivalLabel();
    private static final NavParser PARSER = new NavParser(ARRIVAL, ARRIVAL);

    public static void main(String[] args) {
        assertInstruction("business label", frame(1, MAP, 178, 202, 122), 1);
        assertInstruction("street label", frame(1, MAP, 371, 174, 56), 1);
        assertInstruction("trail label", frame(1, MAP, 175, 174, 160), 1);
        assertInstruction("wrapped instruction above a map label", frame(3, 0x646b75, 179, 267, 122), 3);
        if (PARSER.parse(frame(1, CARD, 178, 202, 122), HEADER) != null) {
            throw new AssertionError("A frame without a detectable boundary should be skipped");
        }
        assertLaneGuidance();
        assertWrappedShield();
        assertNextTurn();
        assertFrameChanges();
        System.out.println("Apple Maps banner regression checks passed.");
    }

    private static void assertFrameChanges() {
        byte[] frame = frame(1, MAP, 178, 202, 122);
        NavParser.Banner first = PARSER.parse(frame, HEADER);
        int original = first.signature();
        // The same buffer is refilled by screencap. The arrival label alone says nothing about the turn.
        fill(frame, 302, 43, 35, 30, CARD);
        NavParser.Banner closer = PARSER.parse(frame, HEADER);
        if (closer == null || closer.signature() == original || first.signature() != original)
            throw new AssertionError("The distance should update without changing an earlier banner");
        fill(frame, 0, 58, NavParser.FRAME_WIDTH, 1, WHITE);
        fill(frame, 0, 56, NavParser.FRAME_WIDTH, 1, CARD);
        fill(frame, 0, 62, NavParser.FRAME_WIDTH, 1, CARD);
        if (PARSER.parse(frame, HEADER) != NavParser.Banner.COVERED)
            throw new AssertionError("A new head unit bar should cover the banner");
        fill(frame, 135, 420, ARRIVAL.width, ARRIVAL.height, MAP);
        if (PARSER.parse(frame, HEADER) != null)
            throw new AssertionError("The route ended when the arrival label disappeared");
        assertInstruction("route returns", frame(1, MAP, 178, 202, 122), 1);
    }

    private static void assertInstruction(String name, byte[] frame, int lines) {
        NavParser.Banner banner = PARSER.parse(frame, HEADER);
        if (banner == null || banner.multiView || banner.icon == null || banner.headline == null
                || banner.lines.size() != lines || banner.nextTurn != null) {
            throw new AssertionError(name + ": expected an arrow, a distance and " + lines + " instruction rows");
        }
        for (int i = 0; i < lines; i++) {
            if (banner.lines.get(i).top != TEXT_TOP + 40 * i - 1) {
                throw new AssertionError(name + ": unexpected instruction row position");
            }
        }
    }

    private static void assertLaneGuidance() {
        for (int lanes : new int[] {2, 8}) {
            byte[] frame = baseFrame(222, MAP);
            int arrowTop = 31;
            int height = lanes == 2 ? 53 : 31;
            int spacing = lanes == 2 ? 148 : 36;
            int first = lanes == 2 ? 176 : 130;
            for (int i = 0; i < lanes; i++) {
                arrow(frame, first + i * spacing, arrowTop, 22, height, i < lanes / 2 ? WHITE : 0x717c8e);
            }
            word(frame, 127, 102, 109, 11, 25);
            word(frame, 127, 152, 210, 9, 25);
            if (lanes == 8) word(frame, 127, 189, 161, 9, 25);
            if (lanes == 2) addFooter(frame, 200, 250);
            NavParser.Banner banner = PARSER.parse(frame, HEADER);
            if (banner == null || banner.lanes == null || banner.icon != null || banner.headline == null
                    || banner.headline.top != 101 || banner.lines.size() != (lanes == 2 ? 1 : 2)
                    || banner.lanes.width <= (lanes - 1) * spacing
                    || ((banner.nextTurn != null) != (lanes == 2))) {
                throw new AssertionError("Lane strip, distance and instruction were not separated");
            }
            int dim = opacity(banner.lanes, first + (lanes - 1) * spacing + 12, arrowTop + 14);
            int bright = opacity(banner.lanes, first + 12, arrowTop + 14);
            if (dim <= 50 || dim >= bright) throw new AssertionError("Dimmed lanes should still be visible");
        }
    }

    private static void assertWrappedShield() {
        byte[] frame = baseFrame(210, MAP);
        arrow(frame, 132, 36, 34, 54, WHITE);
        word(frame, 328, 30, 86, 10, 26);
        word(frame, 337, 70, 75, 9, 20);
        word(frame, 127, TEXT_TOP, 280, 9, 25);
        // Several glyphs can cover most of a row. The empty margins should stay transparent.
        fill(frame, 127, TEXT_TOP + 10, 255, 2, WHITE);
        fill(frame, 131, 162, 35, 29, WHITE);
        NavParser.Banner banner = PARSER.parse(frame, HEADER);
        if (banner == null || banner.icon == null || banner.headline == null || banner.lines.size() != 3
                || banner.lines.get(1).left < 125 || banner.lines.get(1).width > 287
                || banner.lines.get(2).top != 161 || banner.lines.get(2).height < 29) {
            throw new AssertionError("A road shield wrapped onto its own row should survive");
        }
    }

    private static void assertNextTurn() {
        byte[] frame = frame(1, MAP, 195, 238, 115);
        addFooter(frame, 168, 219);
        NavParser.Banner banner = PARSER.parse(frame, HEADER);
        if (banner == null || banner.lines.size() != 1 || banner.nextTurn == null
                || banner.nextTurn.top != 184 || banner.nextTurn.width < 140) {
            throw new AssertionError("The next turn should have its own arrow and text mask");
        }
        word(frame, 295, 185, 55, 8, 23);
        NavParser.Banner updated = PARSER.parse(frame, HEADER);
        if (updated == null || updated.signature() == banner.signature()) {
            throw new AssertionError("A change in the next turn should update the banner");
        }
        // A map label and another horizontal color change are not evidence of a footer.
        byte[] mapLabel = frame(1, MAP, 175, 186, 153);
        fill(mapLabel, 104, 220, 340, 3, FOOTER);
        assertInstruction("map label above a second edge", mapLabel, 1);
    }

    private static void addFooter(byte[] frame, int divider, int bottom) {
        fill(frame, 104, divider, 340, bottom - divider, FOOTER);
        arrow(frame, 138, divider + 17, 24, 25, WHITE);
        word(frame, 189, divider + 17, 127, 9, 22);
    }

    private static int opacity(NavParser.Mask mask, int x, int y) {
        return mask.alpha[(y - mask.top) * mask.width + x - mask.left] & 0xff;
    }

    private static void arrow(byte[] frame, int left, int top, int width, int height, int rgb) {
        fill(frame, left, top, width, 8, rgb);
        fill(frame, left + width / 2, top + 8, 6, height - 8, rgb);
    }

    private static byte[] frame(int lines, int map, int labelX, int labelY, int labelWidth) {
        int bottom = 168 + 40 * (lines - 1);
        byte[] frame = baseFrame(bottom, map);

        // Draw an arrow and text with clear ink bands at the positions used by full-screen Maps.
        arrow(frame, 132, 36, 38, 55, WHITE);
        word(frame, 302, 43, 108, 11, 30);
        for (int i = 0; i < lines; i++) word(frame, 127, TEXT_TOP + 40 * i, 195, 9, 25);
        word(frame, labelX, labelY, labelWidth, 10, 17);
        return frame;
    }

    private static byte[] baseFrame(int bottom, int map) {
        byte[] frame = new byte[HEADER + NavParser.FRAME_WIDTH * NavParser.FRAME_HEIGHT * 4];
        fill(frame, 0, 0, NavParser.FRAME_WIDTH, NavParser.FRAME_HEIGHT, map);
        fill(frame, 104, 9, 340, bottom - 9, CARD);
        for (int y = 0; y < ARRIVAL.height; y++) {
            for (int x = 0; x < ARRIVAL.width; x++) {
                int gray = ARRIVAL.pixels[y * ARRIVAL.width + x];
                fill(frame, 135 + x, 420 + y, 1, 1, gray * 0x010101);
            }
        }
        return frame;
    }

    private static void word(byte[] frame, int left, int top, int width, int spacing, int height) {
        for (int x = left; x < left + width; x += spacing) fill(frame, x, top, 5, height, WHITE);
    }

    private static void fill(byte[] frame, int left, int top, int width, int height, int rgb) {
        for (int y = top; y < top + height; y++) {
            for (int x = left; x < left + width; x++) {
                int i = HEADER + (y * NavParser.FRAME_WIDTH + x) * 4;
                frame[i] = (byte) (rgb >> 16);
                frame[i + 1] = (byte) (rgb >> 8);
                frame[i + 2] = (byte) rgb;
                frame[i + 3] = (byte) 255;
            }
        }
    }

    private static NavParser.Gray arrivalLabel() {
        Random random = new Random(1);
        int[] pixels = new int[80];
        for (int i = 0; i < pixels.length; i++) pixels[i] = random.nextBoolean() ? 240 : 30;
        return new NavParser.Gray(16, 5, pixels);
    }
}
