package com.crv.dash;

/** Plain Java checks for the log filter: what is parsed, what is kept, and what counts as the same message. */
public final class LogFilterTest {
    public static void main(String[] args) {
        LogFilter.Entry e = LogFilter.parse("2026-12-18 02:20:17.260 14463 14601 I WCP : session started");
        check(e != null && e.time.equals("2026-12-18 02:20:17.260") && e.level.equals("I") && e.tag.equals("WCP")
                && e.message.equals("session started"), "threadtime with year");
        e = LogFilter.parse("12-18 02:20:17.260   100   200 W wpa_supplicant: CTRL-EVENT-DISCONNECTED");
        check(e != null && e.time.equals("12-18 02:20:17.260") && e.tag.equals("wpa_supplicant"), "threadtime without year");
        check(LogFilter.parse("--------- beginning of main") == null, "buffer marker");
        check(LogFilter.parse("# dashi-log 1 | app 0.1") == null, "segment header");
        check(LogFilter.parse("") == null, "empty");

        check(keep("I", "WCP", "anything"), "WCP kept");
        check(keep("I", "AP_MCS", "anything"), "AirPlay kept");
        check(keep("I", "CrvFeed", "x") && keep("D", "ClusterNav", "x"), "app tags kept");
        check(!keep("I", "chatty", "x") && !keep("I", "SurfaceFlinger", "x"), "unknown tags dropped");
        check(keep("I", "MCS", "[DMEDIA_DRV_CARPLAY_AUDIO : Open]"), "carplay driver kept");
        check(!keep("I", "MCS", "[DMEDIA_DRV_CARPLAY : SetProperty: Done]"), "SetProperty Done dropped");
        check(!keep("I", "MCS", "[DMEDIA_DRV_CARPLAY : CopyProperty: Done. err [0]]"), "CopyProperty Done dropped");
        check(keep("I", "MCS", "[DMEDIA_DRV_CARPLAY : CopyProperty: Done. err [5]]"), "CopyProperty failure kept");
        check(!keep("I", "MCS", "[DPORT_IPC : send ok]") && keep("I", "MCS", "[DPORT_IPC : send failed]"), "IPC only on failure");
        check(!keep("I", "MCS", "[IAP2 : packet]") && !keep("I", "MCS", "no component"), "iAP2 spam dropped");
        check(keep("I", "MC", "bluetooth connect") && keep("E", "MC", "connection failed") && !keep("I", "MC", "tick"), "MC");
        check(!keep("V", "LinkManager", "getNetworkInfo") && keep("I", "LinkManager", "state changed"), "LinkManager");
        check(keep("I", "ActivityManager", "Process x has died") && !keep("I", "ActivityManager", "Displayed foo"), "ActivityManager");

        String a = LogFilter.key(entry("WCP", "rx 123 bytes at 0x7fab12"));
        String b = LogFilter.key(entry("WCP", "rx 98765 bytes at 0x1c"));
        check(a.equals(b), "numbers do not change the key");
        check(!a.equals(LogFilter.key(entry("WCP", "tx 123 bytes at 0x7fab12"))), "words do");
        check(!a.equals(LogFilter.key(entry("MCS", "rx 123 bytes at 0x7fab12"))), "tag does");
        for (String tag : new String[] {"CrvDash", "CrvDiagnostic", "CrvClimate", "CrvBubbles", "CrvRange", "CrvJam"}) {
            check(java.util.Arrays.asList(LogFilter.TAGS).contains(tag) && keep("I", tag, "message"),
                    "subscribed to " + tag);
        }
        System.out.println("LogFilter checks passed");
    }

    private static LogFilter.Entry entry(String tag, String message) {
        return new LogFilter.Entry("12-18 00:00:00.000", "I", tag, message);
    }

    private static boolean keep(String level, String tag, String message) {
        return LogFilter.keep(new LogFilter.Entry("12-18 00:00:00.000", level, tag, message));
    }

    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }
}
