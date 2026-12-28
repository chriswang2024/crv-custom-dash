package com.crv.dash;

public final class DiagnosticTimingTest {
    public static final class Payload {
        public long getCurrentPlayTime() { return 34000; }
        public int getTotalPlaytime() { return 202000; }
        public int getPlaybackPositionMs() { return 34100; }
        public String getDuration() { return "private"; }
        public int getElapsedTime() { throw new IllegalStateException("private"); }
        public String getTrackName() { throw new AssertionError("metadata getter called"); }
        public long getGpsTime() { throw new AssertionError("unrelated getter called"); }
    }

    public static void main(String[] args) {
        String counters = DiagnosticTiming.describe(new Payload());
        if (!counters.contains("getCurrentPlayTime=34000(long)")
                || !counters.contains("getTotalPlaytime=202000(int)")
                || !counters.contains("getPlaybackPositionMs=34100(int)")
                || !counters.contains("getElapsedTime=unavailable")
                || counters.contains("private")) throw new AssertionError(counters);
        if (!DiagnosticTiming.describe(new Object()).equals("none")) throw new AssertionError("no counters");
        Payload payload = new Payload();
        if (!"missing".equals(DiagnosticTiming.read(Payload.class, payload, "getTotalPlayTime").detail))
            throw new AssertionError("missing getter");
        if (!"202000(int)".equals(DiagnosticTiming.read(Payload.class, payload, "getTotalPlaytime").detail))
            throw new AssertionError("numeric reading");
        if (DiagnosticTiming.describe(payload, "getCurrentPlayTime").contains("getCurrentPlayTime"))
            throw new AssertionError("getter already read explicitly");
        System.out.println("Diagnostic timing checks passed");
    }
}
