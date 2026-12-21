package com.crv.dash;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Lets the first few copies of a message through in each ten seconds and counts the rest, so that a message the
 * head unit repeats hundreds of times (a list scan, a status poll, a receiver's packet reports) cannot push the
 * rare lines out of a size-limited record. A message is "the same" when its text matches once numbers are ignored,
 * so a repeat with a different counter still counts, and a different message never hides behind it. What was
 * skipped is written as one line, with the last skipped line in it. Pure Java, so it runs in the tests.
 */
final class LogThrottle {
    static final long WINDOW_MS = 10_000;
    static final int ALLOWED = 5;
    private static final int MAX_KEYS = 2048;

    private static final class Seen {
        long windowStart;
        int passed, skipped;
        String lastSkipped;
    }

    private final Map<String, Seen> seen = new HashMap<>();

    /** Adds to {@code out} what to write now for this line: the line itself, and any summary that falls due. */
    void offer(String key, String line, long nowMs, List<String> out) {
        Seen entry = seen.get(key);
        if (entry == null) {
            if (seen.size() >= MAX_KEYS) {
                flushAll(out);
            }
            entry = new Seen();
            entry.windowStart = nowMs;
            seen.put(key, entry);
        } else if (nowMs - entry.windowStart >= WINDOW_MS) {
            summarize(entry, out);
            entry.windowStart = nowMs;
            entry.passed = 0;
        }
        if (entry.passed < ALLOWED) {
            entry.passed++;
            out.add(line);
        } else {
            entry.skipped++;
            entry.lastSkipped = line;
        }
    }

    /** Writes the summaries of windows that have ended, and forgets messages that have gone quiet. */
    void flush(long nowMs, List<String> out) {
        Iterator<Map.Entry<String, Seen>> each = seen.entrySet().iterator();
        while (each.hasNext()) {
            Seen entry = each.next().getValue();
            if (nowMs - entry.windowStart < WINDOW_MS) continue;
            summarize(entry, out);
            each.remove();
        }
    }

    /** Writes every pending summary now, as when the recorder stops. */
    void flushAll(List<String> out) {
        for (Seen entry : seen.values()) summarize(entry, out);
        clear();
    }

    /** A user clearing the log also discards any lines waiting to be summarized. */
    void clear() {
        seen.clear();
    }

    private static void summarize(Seen entry, List<String> out) {
        if (entry.skipped == 0) return;
        out.add("# +" + entry.skipped + " more like this, not stored. The last one: " + entry.lastSkipped);
        entry.skipped = 0;
        entry.lastSkipped = null;
    }
}
