package com.crv.dash;

/** Plain Java checks for the header broadcast decoder, using values captured on the head unit. */
public final class HeaderEventTest {
    public static void main(String[] args) {
        HeaderEvent fan = HeaderEvent.parse(new int[] {2, 10}, new String[] {"13", "4"});
        check(fan != null && fan.kind == HeaderEvent.FAN && fan.level == 4 && fan.interrupt, "fan speed");

        HeaderEvent volume = HeaderEvent.parse(new int[] {2, 27}, new String[] {"12", "10", "32", null});
        check(volume != null && volume.kind == HeaderEvent.VOLUME && volume.level == 10, "volume");
        HeaderEvent basicVolume = HeaderEvent.launcherFeedback(new int[] {2, 8}, new String[] {"12", "0"});
        check(basicVolume != null && basicVolume.kind == HeaderEvent.VOLUME && basicVolume.level == 0,
                "launcher handles the basic volume popup and mute");

        HeaderEvent temps = HeaderEvent.parse(new int[] {2, 11}, new String[] {"0", "68", "1", "71"});
        check(temps != null && temps.kind == HeaderEvent.TEMPS && temps.interrupt
                && "68".equals(temps.passenger) && "71".equals(temps.driver), "passenger is first, driver second");

        HeaderEvent resting = HeaderEvent.parse(new int[] {1, 0}, new String[] {"0", "69", "1", "68"});
        check(resting != null && resting.kind == HeaderEvent.TEMPS && !resting.interrupt, "resting temperatures");

        HeaderEvent words = HeaderEvent.parse(new int[] {2, 11}, new String[] {"0", " LO", "1", "HI "});
        check(words != null && "LO".equals(words.passenger) && "HI".equals(words.driver), "words are kept, trimmed");
        check(Float.isNaN(HeaderEvent.degrees("LO")) && HeaderEvent.degrees("68") == 68f, "degrees");

        check(HeaderEvent.parse(new int[] {1, 0}, new String[] {"0", "   ", "1", "   "}) == null, "blank bar");
        HeaderEvent off = HeaderEvent.temperatures(new int[] {1, 0}, new String[] {"0", "", "1", null}, true);
        check(off != null && off.passenger.isEmpty() && off.driver.isEmpty(), "launcher can clear both setpoints");
        check(HeaderEvent.temperatures(new int[] {1, 0}, new String[] {"3", "CLIMATE"}, true) == null,
                "unrelated header updates leave the setpoints alone");
        check(HeaderEvent.parse(new int[] {1, 0}, new String[] {"3", "CLIMATE"}) == null, "other header text");
        check(HeaderEvent.parse(new int[] {3, 11}, new String[0]) == null, "hide");
        check(HeaderEvent.parse(new int[] {2, 10}, new String[] {"13", "x"}) == null, "bad fan level");
        check(HeaderEvent.parse(new int[] {2, 10}, new String[] {"13", null}) == null, "missing fan level");
        check(HeaderEvent.parse(new int[] {2, 10}, new String[] {"13"}) == null, "short fan parts");
        check(HeaderEvent.parse(new int[] {2, 11}, new String[] {"0", "68"}) == null, "short temperature parts");
        check(HeaderEvent.parse(new int[] {2}, new String[] {"13", "1"}) == null, "short function");
        check(HeaderEvent.parse(null, null) == null, "nothing");
        check(HeaderEvent.parse(new int[] {2, 99}, new String[] {"13", "1"}) == null, "unknown layout");

        for (int routine : new int[] {8, 10, 11, 20, 27, 29}) {
            check(HeaderEvent.popupLayout(new int[] {2, routine}) == routine, "dismiss routine request " + routine);
            check(HeaderEvent.presentedPopupLayout(0x30000 | routine) == routine, "dismiss visible routine popup " + routine);
            check(HeaderEvent.popupLayout(new int[] {3, routine}) == -1, "do not echo dismissals " + routine);
            check(HeaderEvent.presentedPopupLayout(0x10000 | routine) == -1, "ignore normal headers " + routine);
        }
        for (int factory : new int[] {7, 13, 14, 21, 26, 28, 30, 0x10e}) {
            check(HeaderEvent.popupLayout(new int[] {2, factory}) == -1, "leave factory request " + factory);
            check(HeaderEvent.presentedPopupLayout(0x30000 | factory) == -1, "leave visible factory popup " + factory);
        }
        System.out.println("HeaderEvent checks passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("Failed: " + what);
    }
}
