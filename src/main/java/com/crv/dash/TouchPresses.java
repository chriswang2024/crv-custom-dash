package com.crv.dash;

/** Turns the touchscreen's event stream into presses and distinguishes taps from drags. */
final class TouchPresses {
    private static final int SYN = 0, ABS = 3, REPORT = 0, X = 0x35, Y = 0x36;
    private static final int TAP_SLOP = 12;
    int x, y, startX, startY;
    boolean tapped;
    private boolean moved, down, dragged;

    /** True when this event completes the report in which a finger landed. */
    boolean add(int type, int code, int value) {
        tapped = false;
        if (type == ABS && code == X) {
            x = value;
            moved = true;
        } else if (type == ABS && code == Y) {
            y = value;
            moved = true;
        } else if (type == SYN && code == REPORT) {
            // A report without a position is a finger lifting.
            boolean landed = moved && !down;
            if (landed) {
                startX = x;
                startY = y;
                dragged = false;
            } else if (down && moved) {
                dragged |= Math.abs(x - startX) > TAP_SLOP || Math.abs(y - startY) > TAP_SLOP;
            }
            tapped = down && !moved && !dragged;
            down = moved;
            moved = false;
            return landed;
        }
        return false;
    }
}
