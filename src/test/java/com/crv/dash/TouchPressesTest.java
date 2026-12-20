package com.crv.dash;

/** Plain Java checks for turning touchscreen events into presses. */
public final class TouchPressesTest {
    public static void main(String[] args) {
        TouchPresses presses = new TouchPresses();
        check(!position(presses, 300, 120) && presses.add(0, 0, 0), "a finger lands");
        check(presses.x == 300 && presses.y == 120, "where it landed");
        check(!position(presses, 305, 121) && !presses.add(0, 0, 0), "moving is not another press");
        check(!presses.add(0, 2, 0) && !presses.add(0, 0, 0) && presses.tapped,
                "a small movement is still a tap on release");
        check(presses.startX == 300 && presses.startY == 120, "a tap uses the original location");
        check(!position(presses, 10, 20) && presses.add(0, 0, 0) && presses.x == 10, "the next press counts");
        position(presses, 70, 20);
        presses.add(0, 0, 0);
        position(presses, 10, 20);
        presses.add(0, 0, 0);
        presses.add(0, 2, 0);
        check(!presses.add(0, 0, 0) && !presses.tapped, "a drag returning to its origin does not count as a tap");
        System.out.println("TouchPresses checks passed");
    }

    private static boolean position(TouchPresses presses, int x, int y) {
        return presses.add(3, 0x35, x) | presses.add(3, 0x36, y) | presses.add(0, 2, 0);
    }

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }
}
