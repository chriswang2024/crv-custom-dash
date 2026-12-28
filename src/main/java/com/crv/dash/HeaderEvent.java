package com.crv.dash;

/**
 * One change the factory shows in the top bar of the head unit, decoded from the header broadcast that the
 * vehicle service sends to SystemUI. The broadcast has no sender permission, so any app can read it.
 *
 * Seen on the unit (dataFunc, dataPartsString):
 *   [2, 10] [13, level]                    fan speed
 *   [2, 11] [0, passenger, 1, driver]      temperatures, as text ("70", or "LO" / "HI")
 *   [2, 27] [12, volume, 32, null]         volume
 *   [1, 0]  [0, passenger, 1, driver]      the bar's resting temperatures, also sent after each change
 * Each change arrives two or three times within about 300 ms.
 */
final class HeaderEvent {
    static final String ACTION = "com.mitsubishielectric.ada.header.UPDATE";
    static final String EXTRA_FUNCTION = "dataFunc";
    static final String EXTRA_PARTS = "dataPartsString";

    static final int FAN = 1, TEMPS = 2, VOLUME = 3;

    private static final int FUNCTION_SHOW = 1, FUNCTION_INTERRUPT = 2;
    private static final int LAYOUT_RESTING = 0, LAYOUT_FAN = 10, LAYOUT_TEMPS = 11, LAYOUT_VOLUME = 27;

    final int kind;
    /** True for a change the factory would pop the bar up for. False for the resting temperatures. */
    final boolean interrupt;
    /** Temperatures as the factory shows them. Null unless the kind is TEMPS. */
    final String passenger, driver;
    /** Fan speed or volume. Zero for temperatures. */
    final int level;

    private HeaderEvent(int kind, boolean interrupt, String passenger, String driver, int level) {
        this.kind = kind;
        this.interrupt = interrupt;
        this.passenger = passenger;
        this.driver = driver;
        this.level = level;
    }

    /** Returns the change, or null for anything Dashi has no use for. Never throws on odd input. */
    static HeaderEvent parse(int[] function, String[] parts) {
        if (function == null || function.length < 2 || parts == null) return null;
        int how = function[0], layout = function[1];
        if (how == FUNCTION_INTERRUPT) {
            if (layout == LAYOUT_FAN && is(parts, 0, "13")) {
                int level = number(parts, 1);
                return level < 0 ? null : new HeaderEvent(FAN, true, null, null, level);
            }
            if (layout == LAYOUT_VOLUME && is(parts, 0, "12")) {
                int level = number(parts, 1);
                return level < 0 ? null : new HeaderEvent(VOLUME, true, null, null, level);
            }
            if (layout == LAYOUT_TEMPS) return temperatures(parts, true);
        } else if (how == FUNCTION_SHOW && layout == LAYOUT_RESTING) {
            return temperatures(parts, false);
        }
        return null;
    }

    private static HeaderEvent temperatures(String[] parts, boolean interrupt) {
        if (parts.length < 4 || !is(parts, 0, "0") || !is(parts, 2, "1")) return null;
        String passenger = temperature(parts[1]);
        String driver = temperature(parts[3]);
        if (passenger == null && driver == null) return null;
        return new HeaderEvent(TEMPS, interrupt, passenger, driver, 0);
    }

    private static String temperature(String part) {
        if (part == null) return null;
        String value = part.trim();
        return value.matches("[0-9]{1,3}(\\.[0-9]{1,2})?|LO|HI") ? value : null;
    }

    private static boolean is(String[] parts, int at, String value) {
        return parts.length > at && value.equals(parts[at]);
    }

    private static int number(String[] parts, int at) {
        if (parts.length <= at || parts[at] == null) return -1;
        String text = parts[at].trim();
        if (text.isEmpty() || text.length() > 3) return -1;
        int value = 0;
        for (int i = 0; i < text.length(); i++) {
            int digit = text.charAt(i) - '0';
            if (digit < 0 || digit > 9) return -1;
            value = value * 10 + digit;
        }
        return value;
    }

    /** A temperature as a number, or NaN for words such as LO and HI. */
    static float degrees(String text) {
        try {
            return Float.parseFloat(text);
        } catch (NumberFormatException words) {
            return Float.NaN;
        }
    }
}
