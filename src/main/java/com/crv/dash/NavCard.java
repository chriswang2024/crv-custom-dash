package com.crv.dash;

import android.graphics.Bitmap;

/** The navigation side of the cluster card: white-on-clear pictures of the arrow and the text. */
final class NavCard {
    /** Null when the banner has no arrow. */
    final Bitmap icon;
    final Bitmap lanes;
    /** The distance, or null when the banner shows only words. */
    final Bitmap headline;
    final Bitmap[] lines;
    final Bitmap nextTurn;
    /** True when the pictures came from CarPlay's multi-view screen, whose distance text is smaller. */
    final boolean multiView;

    NavCard(Bitmap icon, Bitmap headline, Bitmap[] lines, boolean multiView) {
        this(icon, null, headline, lines, null, multiView);
    }

    private NavCard(Bitmap icon, Bitmap lanes, Bitmap headline, Bitmap[] lines, Bitmap nextTurn, boolean multiView) {
        this.icon = icon;
        this.lanes = lanes;
        this.headline = headline;
        this.lines = lines;
        this.nextTurn = nextTurn;
        this.multiView = multiView;
    }

    static NavCard from(NavParser.Banner banner) {
        Bitmap[] lines = new Bitmap[banner.lines.size()];
        for (int i = 0; i < lines.length; i++) lines[i] = bitmap(banner.lines.get(i));
        return new NavCard(bitmap(banner.icon), bitmap(banner.lanes), bitmap(banner.headline), lines,
                bitmap(banner.nextTurn), banner.multiView);
    }

    private static Bitmap bitmap(NavParser.Mask mask) {
        if (mask == null) return null;
        int[] colors = new int[mask.alpha.length];
        for (int i = 0; i < colors.length; i++) colors[i] = ((mask.alpha[i] & 0xff) << 24) | 0xffffff;
        return Bitmap.createBitmap(colors, mask.width, mask.height, Bitmap.Config.ARGB_8888);
    }
}
