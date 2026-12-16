package com.crv.dash;

/** Decode only the confirmed wheel volume, never the preliminary request with the old value. */
final class VolumeFeedback {
    static final int MAX = 40;

    static int parse(String line) {
        if (!line.contains("Interface2Display.requestStrgSwEventFb(")
                || !line.contains("CALL requestFbType:1 VOLUME ") || !line.contains(" emptyFb:0 ")) return -1;
        String key = " CurrentVolume:";
        int index = line.indexOf(key);
        if (index < 0) return -1;
        int from = index + key.length();
        int end = line.indexOf(' ', from);
        if (end <= from || end > from + 2) return -1;
        int value = 0;
        for (int i = from; i < end; i++) {
            int digit = line.charAt(i) - '0';
            if (digit < 0 || digit > 9) return -1;
            value = value * 10 + digit;
        }
        return value <= MAX ? value : -1;
    }
}
