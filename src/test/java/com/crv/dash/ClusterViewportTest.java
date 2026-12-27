package com.crv.dash;

public final class ClusterViewportTest {
    public static void main(String[] args) {
        ClusterViewport crv = new ClusterViewport(800, 480, false);
        check(crv.cardScale == 1 && crv.cardX == 0 && crv.cardY == 0, "original CR-V layout");
        ClusterViewport larger = new ClusterViewport(1200, 720, false);
        check(larger.cardScale == 1.5f && larger.cardX == 0 && larger.cardY == 0, "same aspect ratio");
        for (int[] display : new int[][] { {800, 480}, {1280, 480}, {640, 480}, {480, 640} }) {
            ClusterViewport standard = new ClusterViewport(display[0], display[1], false);
            ClusterViewport compact = new ClusterViewport(display[0], display[1], true);
            check(standard.cardScale == Math.min(standard.xScale, standard.yScale), "uniform scale");
            check(compact.cardScale < standard.cardScale, "compact makes the card smaller");
            check(compact.cardX + 610 * compact.cardScale < standard.cardX + 610 * standard.cardScale,
                    "compact pulls in the right edge");
            check(compact.cardX + 110 * compact.cardScale > 100 * compact.xScale
                    && compact.cardY + 206 * compact.cardScale < 240 * compact.yScale,
                    "compact card stays within the factory cover");
        }
        System.out.println("Cluster viewport checks passed");
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
