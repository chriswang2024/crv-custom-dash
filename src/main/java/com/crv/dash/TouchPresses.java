package com.crv.dash;

/** Turns the touchscreen's event stream into presses: one for each time a finger lands. */
final class TouchPresses {
    private static final int SYN = 0, ABS = 3, REPORT = 0, X = 0x35, Y = 0x36;
    int x, y;
    private boolean moved, down;

    /** True when this event completes the report in which a finger landed. */
    boolean add(int type, int code, int value) {
        if (type == ABS && code == X) {
            x = value;
            moved = true;
        } else if (type == ABS && code == Y) {
            y = value;
            moved = true;
        } else if (type == SYN && code == REPORT) {
            // A report without a position is a finger lifting.
            boolean landed = moved && !down;
            down = moved;
            moved = false;
            return landed;
        }
        return false;
    }
}
