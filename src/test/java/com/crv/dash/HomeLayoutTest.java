package com.crv.dash;

/** Plain Java checks of the positions used for the launcher artwork and touch targets. */
public final class HomeLayoutTest {
    public static void main(String[] args) {
        checkTile(HomeLayout.AUDIO, 52, 98);
        checkTile(HomeLayout.PHONE, 421, 98);
        checkTile(HomeLayout.INFO, 52, 182);
        checkTile(HomeLayout.SETTINGS, 421, 182);
        checkTile(HomeLayout.HONDALINK, 52, 266);
        checkTile(HomeLayout.CARPLAY, 421, 266);

        for (int page = 0; page < HomeLayout.PAGES; page++) {
            check(HomeLayout.dotX(page) == 340 + 30 * page, "page dot " + page);
        }

        System.out.println("HomeLayout checks passed");
    }

    private static void checkTile(int tile, int left, int top) {
        check(HomeLayout.tileLeft(tile) == left, "left of tile " + tile);
        check(HomeLayout.tileTop(tile) == top, "top of tile " + tile);
    }

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }
}
