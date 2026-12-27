package com.crv.dash;

/**
 * What the factory climate screen is showing: the A/C choice, the airflow mode and the fan speed.
 *
 * Dashi may not talk to the climate service, which only factory-signed apps can use. So it follows the factory
 * screen by looking at it. Each control is read from one pixel, seen through a pinhole in Dashi's own picture
 * (see ClimateView). A selected or lit control is a clearly brighter blue than an idle one. Coordinates are those
 * of the head unit's 800 x 480 screen, measured on a 2022 CR-V.
 */
final class ClimateState {
    static final int NO_MODE = -1;
    static final int FAN_STEPS = 7;

    // The factory touch targets: left, top, right, bottom. A/C is "On" then "Off". Modes run left to right:
    // face, face and feet, feet, feet and defrost.
    static final int[][] AC = {{176, 93, 466, 155}, {472, 93, 762, 155}};
    static final int[][] MODES = {
        {176, 177, 318, 238}, {324, 177, 466, 238}, {472, 177, 614, 238}, {620, 177, 762, 238}};
    // Fan bars: left edge, and the top of the first bar (each one to the right is 12 higher). All end at 448.
    static final int[] FAN_LEFT = {172, 257, 342, 427, 512, 597, 682};
    static final int FAN_WIDTH = 79, FAN_FIRST_TOP = 370, FAN_RISE = 12, FAN_BOTTOM = 448;

    /** Where each control is probed: one pixel clear of text and symbols, placed where ClimateView draws plain card. */
    static final int[][] PROBES = new int[2 + 4 + FAN_STEPS][];
    static {
        int n = 0;
        PROBES[n++] = new int[] {AC[0][0] + 3, 151};
        PROBES[n++] = new int[] {AC[1][2] - 3, 151};
        for (int[] r : MODES) PROBES[n++] = new int[] {r[0] + 8, 207};
        for (int x : FAN_LEFT) PROBES[n++] = new int[] {x + FAN_WIDTH / 2, 438};
    }

    // Blue brightness, measured: selected A/C and mode tiles 163-165, idle ones 68-79. Lit fan bars 200-222, idle 114-132.
    // Everything is blue: red is at most 0.27 of blue on the tiles and 0.7 on the bars. A camera picture or a message
    // over the factory screen is not, which is how it is told apart.
    private static final int SEEN_MINIMUM = 55;
    private static final int TILE_LIT = 120;
    private static final int FAN_LIT = 165;

    final boolean acOn, acOff;
    /** 0 to 3, or NO_MODE. */
    final int mode;
    /** 0 to 7. */
    final int fan;

    /** The two color channels used by read(), in probe order. Never retains the captured screen. */
    static String diagnostic(byte[] frame, int offset) {
        StringBuilder probes = new StringBuilder();
        for (int[] point : PROBES) {
            int at = offset + (point[1] * NavParser.FRAME_WIDTH + point[0]) * 4;
            if (at + 2 >= frame.length) return "incomplete frame";
            if (probes.length() > 0) probes.append(',');
            probes.append(frame[at] & 255).append('/').append(frame[at + 2] & 255);
        }
        ClimateState result = read(frame, offset);
        String parsed = result == null ? "unrecognized" : "acOn=" + result.acOn + " acOff=" + result.acOff
                + " mode=" + result.mode + " fan=" + result.fan;
        return parsed + " red/blue[AC,mode,fan]=" + probes;
    }

    ClimateState(boolean acOn, boolean acOff, int mode, int fan) {
        this.acOn = acOn;
        this.acOff = acOff;
        this.mode = mode;
        this.fan = fan;
    }

    /**
     * Reads the state from a raw frame (pixels start at `offset`, RGBA). Returns null when the frame is not a
     * clear picture of the factory screen: while it fades in or out, or when something else is covering it.
     */
    static ClimateState read(byte[] frame, int offset) {
        int[] blue = new int[PROBES.length];
        for (int i = 0; i < blue.length; i++) {
            int at = offset + (PROBES[i][1] * NavParser.FRAME_WIDTH + PROBES[i][0]) * 4 + 2;
            if (at >= frame.length) return null;
            blue[i] = frame[at] & 0xff;
            int red = frame[at - 2] & 0xff;
            if (blue[i] < SEEN_MINIMUM) return null;
            if (i < 6 ? red * 2 > blue[i] : red * 5 > blue[i] * 4) return null;
        }
        boolean on = blue[0] >= TILE_LIT, off = blue[1] >= TILE_LIT;
        if (on && off) return null;
        int mode = NO_MODE;
        for (int i = 0; i < 4; i++) {
            if (blue[2 + i] < TILE_LIT) continue;
            if (mode != NO_MODE) return null;
            mode = i;
        }
        int fan = 0;
        while (fan < FAN_STEPS && blue[6 + fan] >= FAN_LIT) fan++;
        // Bars light from the left, so a lit bar after a gap means this is not a settled picture.
        for (int i = fan; i < FAN_STEPS; i++) if (blue[6 + i] >= FAN_LIT) return null;
        return new ClimateState(on, off, mode, fan);
    }

    /** What a tap at this screen position will do, assuming the factory accepts it. Same state if it hits nothing. */
    ClimateState tapped(int x, int y) {
        if (inside(AC[0], x, y)) return new ClimateState(true, false, mode, fan);
        if (inside(AC[1], x, y)) return new ClimateState(false, true, mode, fan);
        for (int i = 0; i < MODES.length; i++) if (inside(MODES[i], x, y)) return new ClimateState(acOn, acOff, i, fan);
        for (int i = 0; i < FAN_STEPS; i++) {
            int top = FAN_FIRST_TOP - i * FAN_RISE;
            if (x >= FAN_LEFT[i] && x < FAN_LEFT[i] + FAN_WIDTH && y >= top && y < FAN_BOTTOM)
                return new ClimateState(acOn, acOff, mode, i + 1);
        }
        return this;
    }

    boolean same(ClimateState other) {
        return other != null && acOn == other.acOn && acOff == other.acOff && mode == other.mode && fan == other.fan;
    }

    private static boolean inside(int[] r, int x, int y) {
        return x >= r[0] && x < r[2] && y >= r[1] && y < r[3];
    }
}
