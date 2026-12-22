package com.crv.dash;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Decides which cover read from the screen belongs to the song that is playing, and remembers the last few.
 *
 * Nothing on the screen says which song a picture is for, and CarPlay changes the picture at its own pace. A
 * picture is therefore only taken once the song has had time to settle and it has stayed the same for a
 * moment, and the previous song's picture is not taken straight away. The factory artwork always comes first:
 * the screen is only used while there is none.
 *
 * This class has no Android dependencies, so it can be tested on a computer.
 */
final class CoverTracker {
    // The factory artwork takes up to about 4 s over wireless CarPlay. Give it that long first.
    static final long SETTLE_MS = 4000;
    static final long STABLE_MS = 1500;
    // A longer gap between two sightings means the screen showed something else in between.
    private static final long GAP_MS = 2000;
    // Two songs can share a picture, so the previous one is only refused for a while.
    static final long STALE_MS = 8000;
    // Later than this after a song change, a picture is only replaced by a sharper copy of itself.
    static final long REPLACE_MS = 12000;
    private static final int KEPT = 8;

    private static final int GRID = 8;
    // Mean difference per color channel between two thumbnails of the same picture.
    private static final int SAME_FRAME = 4;
    private static final int SAME_PICTURE = 12;

    /** The head unit, or the adapter in front of it, sends this grey picture icon when it has no cover. */
    private static final int[] PLACEHOLDER = placeholder();

    private final Map<String, CoverParser.Cover> covers =
            new LinkedHashMap<String, CoverParser.Cover>(KEPT, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, CoverParser.Cover> eldest) {
                    return size() > KEPT;
                }
            };

    private String key, title, album;
    private long since;
    private boolean wanted;
    // The picture of the song playing now, from either source, and that of the song before it.
    private int[] shown, previous;
    private String previousAlbum;
    private CoverParser.Cover candidate;
    private long candidateSince, candidateSeen;

    /** The song playing now has factory artwork, so nothing is needed from the screen. */
    synchronized void factory(String title, String artist, String album, int[] thumbnail, long now) {
        follow(title, artist, album, now);
        wanted = false;
        shown = thumbnail;
    }

    /** The song playing now has no factory artwork. Returns the cover already read for it, or null. */
    synchronized CoverParser.Cover missing(String title, String artist, String album, long now) {
        follow(title, artist, album, now);
        wanted = true;
        CoverParser.Cover cover = covers.get(key);
        if (cover != null) shown = thumbnail(cover.pixels, cover.size, cover.size);
        return cover;
    }

    /** The cover already read for a song, without changing what is being looked for. */
    synchronized CoverParser.Cover find(String title, String artist, String album) {
        return covers.get(key(title, artist, album));
    }

    /** Nothing that needs a cover is playing. */
    synchronized void idle() {
        wanted = false;
        candidate = null;
    }

    synchronized boolean wanted() {
        return wanted;
    }

    /**
     * Takes what the screen shows now, or null when it shows no cover. Returns true when it becomes the
     * cover of the song playing.
     */
    synchronized boolean offer(CoverParser.Cover cover, long now) {
        if (!wanted || cover == null) {
            candidate = null;
            return false;
        }
        int[] look = thumbnail(cover.pixels, cover.size, cover.size);
        if (candidate == null || candidate.rank != cover.rank || now - candidateSeen > GAP_MS
                || distance(look, thumbnail(candidate.pixels, candidate.size, candidate.size)) > SAME_FRAME) {
            candidate = cover;
            candidateSince = candidateSeen = now;
            return false;
        }
        candidateSeen = now;
        long age = now - since;
        if (age < SETTLE_MS || now - candidateSince < STABLE_MS) return false;
        boolean sameAlbum = !album.isEmpty() && album.equals(previousAlbum);
        if (age < STALE_MS && !sameAlbum && previous != null && distance(look, previous) <= SAME_PICTURE) {
            return false;
        }
        CoverParser.Cover kept = covers.get(key);
        if (kept != null) {
            boolean same = distance(look, thumbnail(kept.pixels, kept.size, kept.size)) <= SAME_PICTURE;
            if (same ? cover.rank <= kept.rank : age >= REPLACE_MS) return false;
        }
        covers.put(key, cover);
        shown = look;
        return true;
    }

    private void follow(String title, String artist, String album, long now) {
        String next = key(title, artist, album);
        if (next.equals(key)) return;
        // The artist and album can follow the title a moment later. That is still the same song.
        if (!clean(title).equals(this.title)) {
            if (shown != null) {
                previous = shown;
                previousAlbum = this.album;
            }
            shown = null;
        }
        key = next;
        this.title = clean(title);
        this.album = clean(album);
        since = now;
        candidate = null;
    }

    private static String clean(String text) {
        return text == null ? "" : text;
    }

    private static String key(String title, String artist, String album) {
        return clean(title) + "\n" + clean(artist) + "\n" + clean(album);
    }

    /** The average color of each cell of a grid over the picture: red, green and blue for each. */
    static int[] thumbnail(int[] pixels, int width, int height) {
        int[] cells = new int[GRID * GRID * 3];
        for (int row = 0; row < GRID; row++) {
            for (int column = 0; column < GRID; column++) {
                int red = 0, green = 0, blue = 0, count = 0;
                for (int y = row * height / GRID; y < (row + 1) * height / GRID; y++) {
                    for (int x = column * width / GRID; x < (column + 1) * width / GRID; x++) {
                        int color = pixels[y * width + x];
                        red += color >> 16 & 0xff;
                        green += color >> 8 & 0xff;
                        blue += color & 0xff;
                        count++;
                    }
                }
                if (count == 0) continue;
                int at = (row * GRID + column) * 3;
                cells[at] = red / count;
                cells[at + 1] = green / count;
                cells[at + 2] = blue / count;
            }
        }
        return cells;
    }

    private static int distance(int[] a, int[] b) {
        int sum = 0;
        for (int i = 0; i < a.length; i++) sum += Math.abs(a[i] - b[i]);
        return sum / a.length;
    }

    /** Whether factory artwork is only the placeholder, given its thumbnail. */
    static boolean isPlaceholder(int[] thumbnail) {
        return distance(thumbnail, PLACEHOLDER) <= 3;
    }

    private static int[] placeholder() {
        // A grey square of brightness 31 with an icon in the middle, measured from the file received.
        int[][] middle = {
            {79, 79, 79, 79},
            {84, 74, 53, 89},
            {114, 59, 84, 108},
            {80, 80, 80, 80},
        };
        int[] cells = new int[GRID * GRID * 3];
        for (int row = 0; row < GRID; row++) {
            for (int column = 0; column < GRID; column++) {
                boolean icon = row >= 2 && row < 6 && column >= 2 && column < 6;
                int value = icon ? middle[row - 2][column - 2] : 31;
                for (int channel = 0; channel < 3; channel++) cells[(row * GRID + column) * 3 + channel] = value;
            }
        }
        return cells;
    }
}
