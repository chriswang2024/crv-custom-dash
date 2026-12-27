package com.crv.dash;

/** Fits the card inside the existing factory cover while keeping type and artwork proportional. */
final class ClusterViewport {
    static final float WIDTH = 800;
    static final float HEIGHT = 480;
    private static final float CARD_CENTER_X = 355;
    private static final float CARD_CENTER_Y = 126;
    private static final float COMPACT_SCALE = 0.86f;
    private static final float COMPACT_LEFT_SHIFT = 25;

    final float xScale, yScale, cardScale, cardX, cardY;

    ClusterViewport(int width, int height, boolean compact) {
        xScale = width / WIDTH;
        yScale = height / HEIGHT;
        cardScale = Math.min(xScale, yScale) * (compact ? COMPACT_SCALE : 1);
        float centerX = compact ? CARD_CENTER_X - COMPACT_LEFT_SHIFT : CARD_CENTER_X;
        cardX = centerX * xScale - CARD_CENTER_X * cardScale;
        cardY = CARD_CENTER_Y * (yScale - cardScale);
    }
}
