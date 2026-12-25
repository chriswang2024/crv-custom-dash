package com.crv.dash;

/** Keeps a settled metadata snapshot while CarPlay is sending the fields of the next track. */
final class TrackMetadata {
    enum Update { UNCHANGED, PENDING, CHANGED }

    // On a skip, Honda can report the next album with the previous title for about 600 ms.
    private static final long SETTLE_MS = 1000;

    private int source = -1;
    private String title, key;
    private String pendingKey;
    private long pendingSince;

    Update update(int source, String title, String artist, String album, boolean carPlay, long now) {
        String key = title + "\n" + artist + "\n" + album;
        if (source == this.source && key.equals(this.key)) {
            clearPending();
            return Update.UNCHANGED;
        }
        if (carPlay && source == this.source && title.equals(this.title)) {
            // An edited tag or another track with the same title can legitimately change these fields.
            if (!key.equals(pendingKey)) {
                pendingKey = key;
                pendingSince = now;
            }
            if (now - pendingSince < SETTLE_MS) return Update.PENDING;
        }
        this.source = source;
        this.title = title;
        this.key = key;
        clearPending();
        return Update.CHANGED;
    }

    void clearPending() {
        pendingKey = null;
    }

    void reset() {
        source = -1;
        clearPending();
    }
}
