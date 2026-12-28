package com.crv.dash;

/** Collects a small, numeric-only excerpt from the existing rolling recorder during one guided check. */
final class DiagnosticLogWindow {
    private static final int LIMIT = 32;
    private static volatile DiagnosticLogWindow active;

    private final StringBuilder excerpt = new StringBuilder();
    private int count;
    private boolean closed;

    static DiagnosticLogWindow start() {
        DiagnosticLogWindow window = new DiagnosticLogWindow();
        active = window;
        return window;
    }

    static void offer(String redactedLine) {
        DiagnosticLogWindow window = active;
        if (window == null) return;
        LogFilter.Entry entry = LogFilter.parse(redactedLine);
        if (entry == null) return;
        String detail = null;
        switch (entry.tag) {
            case "ExternalDisplayOutService":
                int volume = VolumeFeedback.parse(entry.message);
                if (volume >= 0) detail = "confirmed wheel volume=" + volume;
                break;
            case "AvApService":
            case "StrgSwApService":
                int skip = SkipFeedback.parse(entry.message);
                if (skip != SkipFeedback.NONE) detail = "skip action=" + skip;
                break;
            case "CrvVolume":
                if (entry.message.matches("show [0-9]{1,2}|progress restored")) detail = entry.message;
                break;
            case "ClusterPage":
                if (entry.message.matches("page=-?[0-9]+ interrupt=-?[0-9]+ info=-?[0-9]+")) detail = entry.message;
                break;
            default:
                return;
        }
        if (detail != null) window.add(entry.time + " " + entry.tag + " " + detail);
    }

    private synchronized void add(String line) {
        if (closed || count >= LIMIT) return;
        excerpt.append(line).append('\n');
        count++;
    }

    synchronized String finish() {
        closed = true;
        if (active == this) active = null;
        return "Rolling log context (matching events=" + count + ", limit=" + LIMIT + ")\n" + excerpt;
    }
}
