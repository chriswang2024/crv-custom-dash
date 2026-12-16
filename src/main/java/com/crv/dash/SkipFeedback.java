package com.crv.dash;

/** Reads the head unit's log lines for the steering wheel's Next and Previous buttons. */
final class SkipFeedback {
    static final int NONE = 0;
    static final int NEXT = 1;
    static final int PREVIOUS = -1;
    /** The button is being held, which seeks within the song instead of changing it. */
    static final int HELD = 2;

    static int parse(String line) {
        // Logged when a press is handed to the music source, about 0.8 s before the new song is reported.
        if (line.contains("MediaCoreControl.inputButtonEvent(") && line.contains("isPressed = true,")) {
            if (line.endsWith("keycode = 2")) return NEXT;
            if (line.endsWith("keycode = 3")) return PREVIOUS;
            return NONE;
        }
        // Status 2 follows about a second into a long press. Key types 5 and 6 are Previous and Next.
        if (line.contains("sendNoPriorityStrgKeyEvent(") && line.endsWith("sLastStrgSwKeyStatus = 2")
                && (line.contains("KeyType = 5,") || line.contains("KeyType = 6,"))) return HELD;
        return NONE;
    }
}
