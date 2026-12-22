package com.crv.dash;

import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.Log;

/**
 * Fills in the cover of a CarPlay song from the CarPlay screen when the head unit provides none. The covers
 * are kept in memory only.
 */
final class ScreenCovers {
    private static final String TAG = "ClusterNav";
    private static final CoverTracker TRACKER = new CoverTracker();
    // The factory artwork last seen and its thumbnail, so that it is not sampled again on every poll.
    private static Bitmap factoryArtwork;
    private static int[] factoryThumbnail;

    private ScreenCovers() {
    }

    /**
     * For the cluster's polls: notes what is playing, which decides what is read from the screen, and returns
     * the song with a screen cover when it has no artwork of its own. Accepts null.
     */
    static synchronized SongReader.Song follow(SongReader.Song song) {
        if (song == null || !song.carPlay) {
            TRACKER.idle();
            return song;
        }
        long now = SystemClock.elapsedRealtime();
        if (song.artwork == null) {
            return with(song, TRACKER.missing(song.title, song.artist, song.album, now));
        }
        if (song.artwork != factoryArtwork) {
            factoryArtwork = song.artwork;
            factoryThumbnail = thumbnail(song.artwork);
        }
        TRACKER.factory(song.title, song.artist, song.album, factoryThumbnail, now);
        return song;
    }

    /** Returns the song with a cover read earlier, if it needs one and there is one. Accepts null. */
    static SongReader.Song fill(SongReader.Song song) {
        if (song == null || !song.carPlay || song.artwork != null) return song;
        return with(song, TRACKER.find(song.title, song.artist, song.album));
    }

    static boolean wanted() {
        return TRACKER.wanted();
    }

    static void offer(CoverParser.Cover cover) {
        if (TRACKER.offer(cover, SystemClock.elapsedRealtime())) {
            Log.i(TAG, "No factory artwork. Using the cover on the CarPlay screen, " + cover.size + " px");
        }
    }

    static boolean isPlaceholder(Bitmap artwork) {
        return CoverTracker.isPlaceholder(thumbnail(artwork));
    }

    private static int[] thumbnail(Bitmap bitmap) {
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        return CoverTracker.thumbnail(pixels, width, height);
    }

    private static SongReader.Song with(SongReader.Song song, CoverParser.Cover cover) {
        if (cover == null) return song;
        // One bitmap per cover: the views redraw only when they are given a different one.
        synchronized (cover) {
            if (cover.image == null) {
                cover.image = Bitmap.createBitmap(cover.pixels, cover.size, cover.size, Bitmap.Config.ARGB_8888);
            }
        }
        return new SongReader.Song(song.title, song.artist, song.album, (Bitmap) cover.image,
                song.positionSeconds, song.durationSeconds, true);
    }
}
