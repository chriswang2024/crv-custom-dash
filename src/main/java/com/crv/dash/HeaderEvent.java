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
    static final int FUNCTION_DISMISS = 3;
    static final String ACTION_LAYOUT_CHANGED = "com.mitsubishielectric.ada.app.headerservice.ACTION_LAYOUT_CHANGED";
    static final String EXTRA_NEW_LAYOUT = "change.notify.key.NEW";
    private static final int INTERRUPT_NOTIFICATION = 3;
    private static final int LAYOUT_RESTING = 0, LAYOUT_VOLUME_SIMPLE = 8, LAYOUT_FAN = 10, LAYOUT_TEMPS = 11;
    private static final int LAYOUT_SOURCE_CHANGED = 20, LAYOUT_VOLUME = 27, LAYOUT_AUDIO_POWER_OFF = 29;
    static final int FAN_STEPS = 7;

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
                return volume(parts);
            }
        }
        return temperatures(function, parts, false);
    }

    static HeaderEvent launcherFeedback(int[] function, String[] parts) {
        HeaderEvent climate = temperatures(function, parts, true);
        if (climate != null) return climate;
        if (popupLayout(function) == LAYOUT_VOLUME_SIMPLE && parts != null && is(parts, 0, "12")) {
            return volume(parts);
        }
        return parse(function, parts);
    }

    static int popupLayout(int[] function) {
        if (function == null || function.length < 2 || function[0] != FUNCTION_INTERRUPT) return -1;
        return launcherPopup(function[1]);
    }

    static int presentedPopupLayout(int notification) {
        if (notification >>> 16 != INTERRUPT_NOTIFICATION) return -1;
        return launcherPopup(notification & 0xffff);
    }

    /** Keep calls, camera and audio errors, emergencies, and the interactive source selector with Honda. */
    private static int launcherPopup(int layout) {
        switch (layout) {
            case LAYOUT_FAN:
            case LAYOUT_TEMPS:
            case LAYOUT_VOLUME_SIMPLE:
            case LAYOUT_VOLUME:
            case LAYOUT_SOURCE_CHANGED:
            case LAYOUT_AUDIO_POWER_OFF:
                return layout;
            default:
                return -1;
        }
    }

    private static HeaderEvent volume(String[] parts) {
        int level = number(parts, 1);
        return level < 0 ? null : new HeaderEvent(VOLUME, true, null, null, level);
    }

    static HeaderEvent temperatures(int[] function, String[] parts, boolean includeBlank) {
        if (function == null || function.length < 2 || parts == null) return null;
        boolean interrupt = function[0] == FUNCTION_INTERRUPT && function[1] == LAYOUT_TEMPS;
        boolean resting = function[0] == FUNCTION_SHOW && function[1] == LAYOUT_RESTING;
        if (interrupt || resting) return temperatures(parts, interrupt, includeBlank);
        return null;
    }

    private static HeaderEvent temperatures(String[] parts, boolean interrupt, boolean includeBlank) {
        if (parts.length < 4 || !is(parts, 0, "0") || !is(parts, 2, "1")) return null;
        String passenger = parts[1] == null ? "" : parts[1].trim();
        String driver = parts[3] == null ? "" : parts[3].trim();
        // The bar is blank while the climate system is off or starting.
        if (!includeBlank && (passenger.isEmpty() || driver.isEmpty())) return null;
        return new HeaderEvent(TEMPS, interrupt, passenger, driver, 0);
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
