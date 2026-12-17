package com.crv.dash;

/** Positions shared by the launcher artwork and its controls on the 800 × 480 reference layout. */
final class HomeLayout {
    static final int PAGES = 5, LAST_PAGE = PAGES - 1;
    private static final int[] COLUMNS = {52, 421}, ROWS = {98, 182, 266};
    static final int TILE_WIDTH = 328, TILE_HEIGHT = 76;
    static final int AUDIO = 0, PHONE = 1, INFO = 2, SETTINGS = 3, HONDALINK = 4, CARPLAY = 5, TILES = 6;
    static final int DASHI = TILES, APPS = TILES + 1, CONTROLS = TILES + 2;
    static final int ROUND_Y = 384, DASHI_X = 92, APPS_X = 708, ROUND_RADIUS = 25;
    static final int DOTS_Y = 467;
    private static final int DOTS_X = 340, DOTS_STEP = 30;

    private HomeLayout() {
    }

    static int tileLeft(int tile) {
        return COLUMNS[tile % COLUMNS.length];
    }

    static int tileTop(int tile) {
        return ROWS[tile / COLUMNS.length];
    }

    static int dotX(int page) {
        return DOTS_X + DOTS_STEP * page;
    }
}
