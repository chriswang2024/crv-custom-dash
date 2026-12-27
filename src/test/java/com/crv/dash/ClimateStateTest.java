package com.crv.dash;

/** Plain Java checks for reading the factory climate screen, with brightness values measured on the head unit. */
public final class ClimateStateTest {
    private static final int HEADER = 12;
    // Measured blue values: selected tile, idle tile, lit fan bar, idle fan bar, and a dark frame between screens.
    private static final int TILE_ON = 163, TILE_OFF = 73, BAR_ON = 208, BAR_OFF = 115, DARK = 8;

    public static void main(String[] args) {
        // A/C Off, defrost mode, fan 7 (the last frame of the recorded run).
        ClimateState all = ClimateState.read(frame(false, true, 3, 7), HEADER);
        check(all != null && !all.acOn && all.acOff && all.mode == 3 && all.fan == 7, "off, defrost, fan 7");

        ClimateState none = ClimateState.read(frame(false, false, -1, 0), HEADER);
        check(none != null && !none.acOn && !none.acOff && none.mode == ClimateState.NO_MODE && none.fan == 0,
                "nothing selected, which is how the screen usually opens");

        ClimateState on = ClimateState.read(frame(true, false, 1, 2), HEADER);
        check(on != null && on.acOn && !on.acOff && on.mode == 1 && on.fan == 2, "on, face and feet, fan 2");
        for (int level = 0; level <= 7; level++)
            check(ClimateState.read(frame(true, false, 0, level), HEADER).fan == level, "fan " + level);
        for (int mode = 0; mode < 4; mode++)
            check(ClimateState.read(frame(true, false, mode, 1), HEADER).mode == mode, "mode " + mode);

        check(ClimateState.read(frame(true, false, 0, 3, DARK), HEADER) == null, "dark frame between screens");
        byte[] both = frame(true, true, 0, 3);
        check(ClimateState.read(both, HEADER) == null, "both A/C choices selected");
        byte[] twoModes = frame(true, false, 0, 3);
        set(twoModes, ClimateState.PROBES[3], TILE_ON);
        check(ClimateState.read(twoModes, HEADER) == null, "two modes selected");
        byte[] gap = frame(true, false, 0, 2);
        set(gap, ClimateState.PROBES[6 + 4], BAR_ON);
        check(ClimateState.read(gap, HEADER) == null, "a lit fan bar after a gap");
        check(ClimateState.read(new byte[100], HEADER) == null, "short frame");
        check(ClimateState.diagnostic(frame(true, false, 1, 2), HEADER).contains("mode=1 fan=2 red/blue[AC,mode,fan]=0/163"),
                "decoded climate and probe readings");
        check(ClimateState.diagnostic(gap, HEADER).startsWith("unrecognized red/blue"), "failed probe evidence kept");
        check(ClimateState.diagnostic(new byte[100], HEADER).equals("incomplete frame"), "short diagnostic frame");
        // A gray picture, such as a camera, over the factory screen.
        byte[] camera = new byte[HEADER + NavParser.FRAME_WIDTH * NavParser.FRAME_HEIGHT * 4];
        java.util.Arrays.fill(camera, (byte) 100);
        check(ClimateState.read(camera, HEADER) == null, "something else covers the screen");

        ClimateState state = new ClimateState(false, false, ClimateState.NO_MODE, 2);
        check(state.tapped(300, 124).acOn && !state.tapped(300, 124).acOff, "tap A/C On");
        check(state.tapped(600, 124).acOff, "tap A/C Off");
        check(state.tapped(250, 207).mode == 0 && state.tapped(700, 207).mode == 3, "tap modes");
        check(state.tapped(210, 420).fan == 1 && state.tapped(720, 420).fan == 7, "tap fan bars");
        // The first bar is short, so a tap above it is not on it. The last one is tall.
        check(state.tapped(210, 340).fan == 2 && state.tapped(720, 310).fan == 7, "bars rise to the right");
        check(state.tapped(10, 10) == state && state.tapped(470, 124) == state, "a tap in the gap does nothing");
        System.out.println("ClimateState checks passed");
    }

    private static byte[] frame(boolean on, boolean off, int mode, int fan) {
        return frame(on, off, mode, fan, -1);
    }

    private static byte[] frame(boolean on, boolean off, int mode, int fan, int forced) {
        byte[] data = new byte[HEADER + NavParser.FRAME_WIDTH * NavParser.FRAME_HEIGHT * 4];
        int[][] p = ClimateState.PROBES;
        set(data, p[0], forced >= 0 ? forced : on ? TILE_ON : TILE_OFF);
        set(data, p[1], forced >= 0 ? forced : off ? TILE_ON : TILE_OFF);
        for (int i = 0; i < 4; i++) set(data, p[2 + i], forced >= 0 ? forced : i == mode ? TILE_ON : TILE_OFF);
        for (int i = 0; i < 7; i++) set(data, p[6 + i], forced >= 0 ? forced : i < fan ? BAR_ON : BAR_OFF);
        return data;
    }

    private static void set(byte[] data, int[] at, int blue) {
        data[HEADER + (at[1] * NavParser.FRAME_WIDTH + at[0]) * 4 + 2] = (byte) blue;
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("Failed: " + what);
    }
}
