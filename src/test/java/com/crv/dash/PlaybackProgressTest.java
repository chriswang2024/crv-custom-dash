package com.crv.dash;

public final class PlaybackProgressTest {
    public static void main(String[] args) {
        PlaybackProgress p = new PlaybackProgress();
        check(!p.update(-1, -1) && p.fraction() == 0 && p.positionText().equals("--:--"), "unknown time");
        check(p.update(0, 3601) && p.positionText().equals("0:00") && p.durationText().equals("1:00:01"), "start");
        check(!p.update(0, 3601), "unchanged poll");
        String duration = p.durationText();
        check(p.update(3599, 3601) && p.durationText() == duration && p.positionText().equals("59:59"), "tick");
        check(p.update(3600, 7200) && p.positionText().equals("1:00:00") && p.fraction() == 0.5f, "hour");
        check(p.update(3600, 3599) && p.fraction() == 1 && p.durationText().equals("59:59"), "duration alone");
        check(p.update(-1, -1) && p.durationText().equals("--:--") && p.fraction() == 0, "stop");
        System.out.println("PlaybackProgress checks passed");
    }

    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }
}
