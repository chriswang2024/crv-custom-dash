package com.crv.dash;

/** Replays the steering wheel events captured on the head unit. */
public final class EnterButtonTest {
    private static final String PREFIX = "I/StrgSwApService( 1159): StrgSwApService.";
    private static final String EVENT = PREFIX + "sendNoPriorityStrgKeyEvent(2963):";
    private static final String ENTER = "KeyType = 4, sLastStrgSwKeyStatus = ";

    public static void main(String[] args) {
        EnterButton button = new EnterButton();
        check(!button.pressed(EVENT + ENTER + "0"), "release without press");
        check(!button.pressed(EVENT + "KeyType = 6, sLastStrgSwKeyStatus = 1"), "next");
        check(!button.pressed(EVENT + "KeyType = 5, sLastStrgSwKeyStatus = 1"), "previous");
        check(!button.pressed(EVENT + "KeyType = 18, sLastStrgSwKeyStatus = 1"), "home");
        check(!button.pressed(PREFIX + "sendStrgKeyEventLog(2982):type = 4, status = 1"), "duplicate routing log");
        check(button.pressed(EVENT + ENTER + "1"), "first Enter press");
        check(!button.pressed(EVENT + ENTER + "1"), "repeated press");
        check(!button.pressed(EVENT + ENTER + "2"), "held");
        check(!button.pressed(EVENT + ENTER + "0"), "release");
        check(button.pressed(EVENT + ENTER + "1"), "second Enter press");
        System.out.println("EnterButton checks passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("Failed: " + what);
    }
}
