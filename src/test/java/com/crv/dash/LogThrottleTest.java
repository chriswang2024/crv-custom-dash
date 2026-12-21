package com.crv.dash;

import java.util.ArrayList;
import java.util.List;

/** Plain Java checks for the repeat limit. */
public final class LogThrottleTest {
    public static void main(String[] args) {
        LogThrottle t = new LogThrottle();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 100; i++) t.offer("k", "line " + i, 1000 + i, out);
        check(out.size() == LogThrottle.ALLOWED, "only the allowed number pass in a window");
        t.offer("other", "different", 1200, out);
        check(out.size() == LogThrottle.ALLOWED + 1, "another key is independent");

        out.clear();
        t.offer("k", "line 200", 1000 + LogThrottle.WINDOW_MS + 1, out);
        check(out.size() == 2 && out.get(0).startsWith("# +95 more like this, not stored.") && out.get(0).contains("line 99")
                && out.get(1).equals("line 200"), "next window reports what was skipped, then passes again: " + out);

        out.clear();
        t.flush(1000, out);
        check(out.isEmpty(), "nothing to flush inside the window");
        for (int i = 0; i < 10; i++) t.offer("k", "again " + i, 2_000_000, out);
        out.clear();
        t.flush(2_000_000 + LogThrottle.WINDOW_MS, out);
        check(out.size() == 1 && out.get(0).startsWith("# +5 more"), "flush after the window: " + out);
        out.clear();
        t.flush(9_000_000, out);
        check(out.isEmpty(), "summary written once");

        for (int i = 0; i < 10; i++) t.offer("z", "z" + i, 5, out);
        out.clear();
        t.flushAll(out);
        check(out.size() == 1 && out.get(0).startsWith("# +5 more"), "flushAll: " + out);

        out.clear();
        for (int i = 0; i < 10; i++) t.offer("x", "old", 5, out);
        t.clear();
        out.clear();
        t.offer("x", "new", 6, out);
        t.flushAll(out);
        check(out.size() == 1 && out.get(0).equals("new"), "clear discards old summaries and resets limits");

        LogThrottle many = new LogThrottle();
        out.clear();
        for (int i = 0; i < 5000; i++) many.offer("key" + i, "l" + i, i, out);
        check(out.size() == 5000, "many distinct keys all pass, memory bounded");
        System.out.println("LogThrottle checks passed");
    }

    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }
}
