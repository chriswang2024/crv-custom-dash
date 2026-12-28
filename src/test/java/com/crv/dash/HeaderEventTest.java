package com.crv.dash;

/** Plain Java checks for the header broadcast decoder, using values captured on the head unit. */
public final class HeaderEventTest {
    public static void main(String[] args) {
        HeaderEvent fan = HeaderEvent.parse(new int[] {2, 10}, new String[] {"13", "4"});
        check(fan != null && fan.kind == HeaderEvent.FAN && fan.level == 4 && fan.interrupt, "fan speed");

        HeaderEvent volume = HeaderEvent.parse(new int[] {2, 27}, new String[] {"12", "10", "32", null});
        check(volume != null && volume.kind == HeaderEvent.VOLUME && volume.level == 10, "volume");

        HeaderEvent temps = HeaderEvent.parse(new int[] {2, 11}, new String[] {"0", "68", "1", "71"});
        check(temps != null && temps.kind == HeaderEvent.TEMPS && temps.interrupt
                && "68".equals(temps.passenger) && "71".equals(temps.driver), "passenger is first, driver second");
        HeaderEvent civic = HeaderEvent.parse(new int[] {2, 11}, new String[] {"0", null, "1", "60"});
        check(civic != null && civic.passenger == null && "60".equals(civic.driver), "Civic driver-only change");
        HeaderEvent civicResting = HeaderEvent.parse(new int[] {1, 0}, new String[] {"0", "", "1", "LO"});
        check(civicResting != null && !civicResting.interrupt && civicResting.passenger == null
                && "LO".equals(civicResting.driver), "Civic driver-only baseline");
        check(HeaderEvent.parse(new int[] {2, 11}, new String[] {"0", null, "1", "unknown"}) == null,
                "an unrecognized field is not a temperature");

        HeaderEvent resting = HeaderEvent.parse(new int[] {1, 0}, new String[] {"0", "69", "1", "68"});
        check(resting != null && resting.kind == HeaderEvent.TEMPS && !resting.interrupt, "resting temperatures");

        HeaderEvent words = HeaderEvent.parse(new int[] {2, 11}, new String[] {"0", " LO", "1", "HI "});
        check(words != null && "LO".equals(words.passenger) && "HI".equals(words.driver), "words are kept, trimmed");
        check(Float.isNaN(HeaderEvent.degrees("LO")) && HeaderEvent.degrees("68") == 68f, "degrees");

        check(HeaderEvent.parse(new int[] {1, 0}, new String[] {"0", "   ", "1", "   "}) == null, "blank bar");
        check(HeaderEvent.parse(new int[] {1, 0}, new String[] {"3", "CLIMATE"}) == null, "other header text");
        check(HeaderEvent.parse(new int[] {3, 11}, new String[0]) == null, "hide");
        check(HeaderEvent.parse(new int[] {2, 10}, new String[] {"13", "x"}) == null, "bad fan level");
        check(HeaderEvent.parse(new int[] {2, 10}, new String[] {"13", null}) == null, "missing fan level");
        check(HeaderEvent.parse(new int[] {2, 10}, new String[] {"13"}) == null, "short fan parts");
        check(HeaderEvent.parse(new int[] {2, 11}, new String[] {"0", "68"}) == null, "short temperature parts");
        check(HeaderEvent.parse(new int[] {2}, new String[] {"13", "1"}) == null, "short function");
        check(HeaderEvent.parse(null, null) == null, "nothing");
        check(HeaderEvent.parse(new int[] {2, 99}, new String[] {"13", "1"}) == null, "unknown layout");
        System.out.println("HeaderEvent checks passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("Failed: " + what);
    }
}
