package com.crv.dash;

import static com.crv.dash.TrackMetadata.Update.CHANGED;
import static com.crv.dash.TrackMetadata.Update.PENDING;
import static com.crv.dash.TrackMetadata.Update.UNCHANGED;

public final class TrackMetadataTest {
    private static final int CARPLAY = 44;
    private static final int BLUETOOTH = 19;

    public static void main(String[] args) {
        nextAlbumArrivesBeforeTitle();
        sameTitleUpdateSettles();
        aGapClearsPendingMetadata();
        sourceChangeIsImmediate();
    }

    private static void nextAlbumArrivesBeforeTitle() {
        TrackMetadata tracks = new TrackMetadata();
        check(CHANGED, tracks.update(CARPLAY, "First", "Artist A", "Album A", true, 0));
        check(PENDING, tracks.update(CARPLAY, "First", "Artist A", "Album B", true, 5000));
        check(PENDING, tracks.update(CARPLAY, "First", "Artist A", "Album B", true, 5400));
        check(CHANGED, tracks.update(CARPLAY, "Second", "Artist B", "Album B", true, 5610));
        check(UNCHANGED, tracks.update(CARPLAY, "Second", "Artist B", "Album B", true, 5800));
    }

    private static void sameTitleUpdateSettles() {
        TrackMetadata tracks = new TrackMetadata();
        check(CHANGED, tracks.update(CARPLAY, "Track", "Artist A", null, true, 0));
        check(PENDING, tracks.update(CARPLAY, "Track", "Artist A", "Album A", true, 5000));
        check(PENDING, tracks.update(CARPLAY, "Track", "Artist B", "Album B", true, 5600));
        check(PENDING, tracks.update(CARPLAY, "Track", "Artist B", "Album B", true, 6200));
        check(CHANGED, tracks.update(CARPLAY, "Track", "Artist B", "Album B", true, 6600));
    }

    private static void aGapClearsPendingMetadata() {
        TrackMetadata tracks = new TrackMetadata();
        check(CHANGED, tracks.update(CARPLAY, "Track", "Artist", "Album A", true, 0));
        check(PENDING, tracks.update(CARPLAY, "Track", "Artist", "Album B", true, 5000));
        check(UNCHANGED, tracks.update(CARPLAY, "Track", "Artist", "Album A", true, 5400));
        check(PENDING, tracks.update(CARPLAY, "Track", "Artist", "Album B", true, 6100));
        tracks.clearPending();
        check(PENDING, tracks.update(CARPLAY, "Track", "Artist", "Album B", true, 7500));
    }

    private static void sourceChangeIsImmediate() {
        TrackMetadata tracks = new TrackMetadata();
        check(CHANGED, tracks.update(BLUETOOTH, "Track", "Artist", "Album A", false, 0));
        check(CHANGED, tracks.update(BLUETOOTH, "Track", "Artist", "Album B", false, 100));
        check(CHANGED, tracks.update(CARPLAY, "Track", "Artist", "Album C", true, 200));
    }

    private static void check(TrackMetadata.Update expected, TrackMetadata.Update actual) {
        if (actual != expected) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
