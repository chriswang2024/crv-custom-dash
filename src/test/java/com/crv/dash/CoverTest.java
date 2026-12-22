package com.crv.dash;

import java.util.Random;

/** Checks finding the cover on synthetic CarPlay screens, and which song it is given to. */
public final class CoverTest {
    private static final int RGBA_OFFSET = 12;
    private static int checks;

    public static void main(String[] args) {
        parser();
        tracker();
        System.out.println("Screen cover checks passed: " + checks);
    }

    private static void parser() {
        for (boolean dark : new boolean[] {false, true}) {
            int background = dark ? 40 : 210, ink = dark ? 255 : 0;

            byte[] frame = screen(background);
            check(CoverParser.parse(frame, RGBA_OFFSET) == null, "A screen without buttons");
            buttons(frame, 150, 423, 27.5, 318, 15, ink);
            check(CoverParser.parse(frame, RGBA_OFFSET) == null, "Now Playing with a blank square");
            picture(frame, 530, 109, 246, 1);
            expect(frame, 244, CoverParser.RANK_NOW_PLAYING);

            int[][] widgets = {{578, 186, 89, 87, CoverParser.RANK_WIDGET},
                    {469, 267, 79, 77, CoverParser.RANK_SMALL_WIDGET}};
            for (int[] widget : widgets) {
                frame = screen(background);
                buttons(frame, 505.5, 697, 22, 424, 13, ink);
                check(CoverParser.parse(frame, RGBA_OFFSET) == null, "A widget without a picture");
                picture(frame, widget[0], widget[1], widget[2], 2);
                expect(frame, widget[3], widget[4]);
            }
        }
    }

    private static void expect(byte[] frame, int size, int rank) {
        CoverParser.Cover cover = CoverParser.parse(frame, RGBA_OFFSET);
        check(cover != null && cover.size == size && cover.rank == rank, "Cover of " + size + " px");
    }

    private static void tracker() {
        CoverParser.Cover first = cover(1, 2), second = cover(2, 2), large = cover(1, 3);
        CoverTracker tracker = new CoverTracker();
        check(!tracker.offer(first, 0), "Nothing is playing");
        check(tracker.missing("One", "A", "X", 0) == null && tracker.wanted(), "A new song needs a cover");
        check(!held(tracker, first, 1000, 3000), "Too soon after the change");
        check(held(tracker, first, 3600, 6000), "A steady picture is taken");
        check(tracker.missing("One", "A", "X", 6100) == first, "And remembered");
        check(held(tracker, large, 7000, 9500), "A sharper copy replaces it");
        check(!held(tracker, second, 20_000, 24_000), "A different picture much later does not");
        check(tracker.find("One", "A", "X") == large, "The sharper copy is kept");

        // The previous song's picture stays on screen for a while after the change.
        tracker.missing("Two", "B", "Y", 30_000);
        check(!held(tracker, large, 30_500, 37_500), "The previous picture is refused at first");
        check(held(tracker, second, 37_600, 40_000), "The new picture is taken");

        // Factory artwork counts as the previous picture too.
        CoverParser.Cover third = cover(3, 2);
        tracker.factory("Three", "C", "Z", CoverTracker.thumbnail(third.pixels, third.size, third.size), 50_000);
        check(!tracker.wanted(), "Factory artwork needs nothing from the screen");
        tracker.missing("Four", "D", "W", 60_000);
        check(!held(tracker, third, 60_500, 67_500), "Stale factory picture");
        check(tracker.missing("One", "A", "X", 70_000) == large, "Returning to a song shows its cover at once");

        // Songs from one album share the picture, so there is no need to wait.
        tracker.missing("Five", "E", "V", 80_000);
        check(held(tracker, second, 84_500, 87_000), "Album picture");
        tracker.missing("Six", "E", "V", 90_000);
        check(held(tracker, second, 94_500, 97_000), "The next song of the album, without the wait for a stale one");

        CoverTracker moving = new CoverTracker();
        moving.missing("One", "A", "X", 0);
        for (long now = 4000; now < 9000; now += 600) {
            check(!moving.offer(now / 600 % 2 == 0 ? first : second, now), "A picture that keeps changing");
        }
        check(!moving.offer(first, 10_000) && !moving.offer(first, 20_000), "Two sightings far apart");

        int[] flat = new int[600 * 600];
        java.util.Arrays.fill(flat, 0xff1f1f1f);
        check(!CoverTracker.isPlaceholder(CoverTracker.thumbnail(flat, 600, 600)), "A plain dark cover");
    }

    /** Offers the picture as the capture does, every 600 ms. */
    private static boolean held(CoverTracker tracker, CoverParser.Cover cover, long from, long to) {
        boolean taken = false;
        for (long now = from; now <= to; now += 600) taken |= tracker.offer(cover, now);
        return taken;
    }

    private static CoverParser.Cover cover(long seed, int rank) {
        Random random = new Random(seed);
        int size = 80;
        int[] blocks = new int[64], pixels = new int[size * size];
        for (int i = 0; i < blocks.length; i++) blocks[i] = 0xff000000 | random.nextInt(0x1000000);
        for (int i = 0; i < pixels.length; i++) pixels[i] = blocks[i / size / 10 * 8 + i % size / 10];
        return new CoverParser.Cover(size, pixels, rank);
    }

    private static byte[] screen(int value) {
        byte[] frame = new byte[RGBA_OFFSET + NavParser.FRAME_WIDTH * NavParser.FRAME_HEIGHT * 4];
        java.util.Arrays.fill(frame, (byte) value);
        return frame;
    }

    private static void set(byte[] frame, int x, int y, int value) {
        int i = RGBA_OFFSET + (y * NavParser.FRAME_WIDTH + x) * 4;
        frame[i] = frame[i + 1] = frame[i + 2] = (byte) value;
    }

    private static void picture(byte[] frame, int left, int top, int size, long seed) {
        Random random = new Random(seed);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) set(frame, left + x, top + y, 80 + random.nextInt(90));
        }
    }

    private static void buttons(byte[] frame, double previous, double next, double width, int middle, int half,
            int ink) {
        for (int triangle = 0; triangle < 2; triangle++) {
            for (int x = 0; x < width; x++) {
                int reach = (int) Math.round(half * x / width);
                int left = (int) Math.round(previous + triangle * width);
                int right = (int) Math.round(next + (triangle + 1) * width);
                for (int y = -reach; y <= reach; y++) {
                    set(frame, left + x, middle + y, ink);
                    set(frame, right - x, middle + y, ink);
                }
            }
        }
    }

    private static void check(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }
}
