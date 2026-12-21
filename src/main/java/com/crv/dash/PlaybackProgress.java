package com.crv.dash;

/** Both card layouts draw these labels many times during a skip or volume fade. */
final class PlaybackProgress {
    private int position = -1, duration = -1;
    private String positionText = "--:--", durationText = "--:--";

    boolean update(int nextPosition, int nextDuration) {
        if (position == nextPosition && duration == nextDuration) return false;
        if (position != nextPosition) positionText = format(nextPosition);
        if (duration != nextDuration) durationText = format(nextDuration);
        position = nextPosition;
        duration = nextDuration;
        return true;
    }

    int position() { return position; }
    String positionText() { return positionText; }
    String durationText() { return durationText; }

    float fraction() {
        return duration > 0 && position >= 0 ? Math.min(1f, (float) position / duration) : 0;
    }

    private static String format(int seconds) {
        if (seconds < 0) return "--:--";
        int hours = seconds / 3600;
        int minutes = seconds / 60 % 60;
        int remainder = seconds % 60;
        String prefix = hours == 0 ? "" : hours + (minutes < 10 ? ":0" : ":");
        return prefix + minutes + (remainder < 10 ? ":0" : ":") + remainder;
    }
}
