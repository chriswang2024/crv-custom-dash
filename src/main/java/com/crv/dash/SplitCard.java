package com.crv.dash;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;

/**
 * The two-card layout on the 800 x 480 logical canvas: navigation on the left, music on the right. ClusterView
 * uses it while there is a navigation banner.
 *
 * The music content starts lower than the navigation content, because a photo of the cluster suggests that the
 * speed readout and the ACC/LKAS labels reach further down on the right. That has not been confirmed on the car.
 */
final class SplitCard {
    // The black panel. It is wider than the single card on both sides, so it covers that card completely.
    static final float PANEL_LEFT = 110;
    static final float PANEL_TOP = 30;
    static final float PANEL_RIGHT = 610;
    static final float PANEL_BOTTOM = 190;
    private static final float RADIUS = 22;

    // Navigation side.
    private static final float NAV_LEFT = 122;
    private static final float NAV_RIGHT = 344;
    private static final float NAV_WIDTH = NAV_RIGHT - NAV_LEFT;
    // With a distance: arrow and distance on top, street below.
    private static final float ICON_TOP = 46;
    private static final float ICON_SIZE = 58;
    private static final float DISTANCE_LEFT = NAV_LEFT + ICON_SIZE + 12;
    private static final float STREET_TOP = 122;
    // Words only ("Proceed to the route"): arrow on the left, words beside it.
    private static final float WORDS_ICON_SIZE = 52;
    private static final float WORDS_CENTER = 108;
    private static final float LINE_PITCH = 32;
    // Scale from CarPlay's pixels to the card. The multi-view distance is drawn smaller by CarPlay.
    private static final float TEXT_SCALE = 0.85f;
    private static final float FULL_DISTANCE_SCALE = 1.0f;
    private static final float MULTI_DISTANCE_SCALE = 1.2f;

    // Music side.
    static final float MUSIC_LEFT = 368;
    static final float MUSIC_RIGHT = 600;
    private static final float ART_TOP = 62;
    private static final float ART_SIZE = 68;
    private static final float ART_RADIUS = ART_SIZE * ClusterView.ART_CORNER;
    private static final float TEXT_LEFT_WITH_ART = MUSIC_LEFT + ART_SIZE + 10;
    private static final float TIME_BASELINE = 150;
    private static final float BAR_TOP = 142;
    private static final float BAR_BOTTOM = 147;
    private static final float TIME_GAP = 7;
    // The title grows to fill the space beside the artwork. A name too long for TITLE_MIN is cut short.
    private static final float TITLE_MIN = 19;
    private static final float TITLE_MAX = 34;
    // The title and artist are centered on this height, and together stay within TEXT_HEIGHT.
    private static final float TEXT_MIDDLE = ART_TOP + ART_SIZE / 2;
    private static final float TEXT_HEIGHT = 70;
    // The font's capital height and the title's line spacing, as fractions of the text size.
    private static final float CAP_HEIGHT = 0.70f;
    private static final float TITLE_PITCH = 1.12f;
    private static final float DESCENT = 0.20f;
    // From the title's descenders down to the artist's baseline.
    private static final float ARTIST_DROP = 16;

    private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint navPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint artistPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint timePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private NavCard nav;
    private String[] title = {"", ""};
    private String artist = "";
    private Bitmap artwork;
    private BitmapShader artShader;
    private int positionSeconds = -1;
    private int durationSeconds = -1;

    SplitCard(Typeface face) {
        background.setColor(0xff000000);
        text(titlePaint, face, 0xffffffff, TITLE_MIN);
        text(artistPaint, face, 0xffc0c8d0, 15);
        text(timePaint, face, 0xffc5d1dc, 13);
        trackPaint.setColor(0xff455361);
        progressPaint.setColor(0xffe8eef4);
    }

    private static void text(TextPaint paint, Typeface face, int color, float size) {
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTypeface(face);
    }

    void setData(SongReader.Song song, NavCard card) {
        nav = card;
        Bitmap next = song == null || song.artwork == null || song.artwork.isRecycled() ? null : song.artwork;
        if (next != artwork) {
            artwork = next;
            artShader = artwork == null ? null : createArtShader(artwork);
        }
        float width = MUSIC_RIGHT - textLeft();
        String name = song == null ? "" : clean(song.title);
        artist = ellipsize(song == null ? "" : clean(song.artist), artistPaint, width);
        fitTitle(name, width);
        positionSeconds = song == null ? -1 : song.positionSeconds;
        durationSeconds = song == null ? -1 : song.durationSeconds;
    }

    /** Picks the largest size at which the whole name fits, then splits it into lines. */
    private void fitTitle(String name, float width) {
        if (!name.isEmpty()) {
            for (float size = TITLE_MAX; size > TITLE_MIN; size--) {
                titlePaint.setTextSize(size);
                String[] lines = wrapWhole(name, titlePaint, width);
                if (lines != null && textHeight(lines) <= TEXT_HEIGHT) {
                    title = lines;
                    return;
                }
            }
        }
        // A long name, or no name at all.
        titlePaint.setTextSize(TITLE_MIN);
        title = wrap(name.isEmpty() ? ClusterView.NO_SONG : name, titlePaint, width);
    }

    /** From the top of the title's capitals to the artist's baseline, or to the title's descenders. */
    private float textHeight(String[] lines) {
        float size = titlePaint.getTextSize();
        float height = size * (CAP_HEIGHT + DESCENT);
        if (!lines[1].isEmpty()) height += size * TITLE_PITCH;
        if (!artist.isEmpty()) height += ARTIST_DROP;
        return height;
    }

    private float textLeft() {
        return artwork == null ? MUSIC_LEFT : TEXT_LEFT_WITH_ART;
    }

    void draw(Canvas canvas) {
        if (nav == null) return;
        canvas.drawRoundRect(new RectF(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM), RADIUS, RADIUS,
                background);
        drawNavigation(canvas);
        drawMusic(canvas);
    }

    private void drawNavigation(Canvas canvas) {
        int count = Math.min(nav.lines.length, nav.headline != null ? 2 : 3);
        float widest = 1;
        for (int i = 0; i < count; i++) widest = Math.max(widest, nav.lines[i].getWidth());

        if (nav.headline != null) {
            drawFitted(canvas, nav.icon, NAV_LEFT, ICON_TOP, ICON_SIZE);
            float scale = nav.multiView ? MULTI_DISTANCE_SCALE : FULL_DISTANCE_SCALE;
            scale = Math.min(scale, (NAV_RIGHT - DISTANCE_LEFT) / nav.headline.getWidth());
            float top = ICON_TOP + (ICON_SIZE - nav.headline.getHeight() * scale) / 2;
            draw(canvas, nav.headline, DISTANCE_LEFT, top, scale);
            float street = Math.min(TEXT_SCALE, NAV_WIDTH / widest);
            for (int i = 0; i < count; i++) {
                draw(canvas, nav.lines[i], NAV_LEFT, STREET_TOP + i * LINE_PITCH, street);
            }
            return;
        }

        float left = NAV_LEFT;
        if (nav.icon != null) {
            drawFitted(canvas, nav.icon, NAV_LEFT, WORDS_CENTER - WORDS_ICON_SIZE / 2, WORDS_ICON_SIZE);
            left = NAV_LEFT + WORDS_ICON_SIZE + 10;
        }
        float scale = Math.min(TEXT_SCALE, (NAV_RIGHT - left) / widest);
        float top = WORDS_CENTER - (count * LINE_PITCH - 6) / 2;
        for (int i = 0; i < count; i++) draw(canvas, nav.lines[i], left, top + i * LINE_PITCH, scale);
    }

    /** Draws a picture as large as fits a square box, centered in it. */
    private void drawFitted(Canvas canvas, Bitmap bitmap, float left, float top, float size) {
        if (bitmap == null) return;
        float scale = size / Math.max(bitmap.getWidth(), bitmap.getHeight());
        draw(canvas, bitmap, left + (size - bitmap.getWidth() * scale) / 2,
                top + (size - bitmap.getHeight() * scale) / 2, scale);
    }

    private void draw(Canvas canvas, Bitmap bitmap, float left, float top, float scale) {
        canvas.drawBitmap(bitmap, null, new RectF(left, top,
                left + bitmap.getWidth() * scale, top + bitmap.getHeight() * scale), navPaint);
    }

    private void drawMusic(Canvas canvas) {
        if (artwork != null && !artwork.isRecycled() && artShader != null) {
            artPaint.setShader(artShader);
            canvas.drawRoundRect(new RectF(MUSIC_LEFT, ART_TOP, MUSIC_LEFT + ART_SIZE, ART_TOP + ART_SIZE),
                    ART_RADIUS, ART_RADIUS, artPaint);
            artPaint.setShader(null);
        }
        float left = textLeft();
        float size = titlePaint.getTextSize();
        float baseline = TEXT_MIDDLE - textHeight(title) / 2 + size * CAP_HEIGHT;
        canvas.drawText(title[0], left, baseline, titlePaint);
        if (!title[1].isEmpty()) {
            baseline += size * TITLE_PITCH;
            canvas.drawText(title[1], left, baseline, titlePaint);
        }
        if (!artist.isEmpty()) canvas.drawText(artist, left, baseline + size * DESCENT + ARTIST_DROP, artistPaint);

        String position = formatTime(positionSeconds);
        String duration = formatTime(durationSeconds);
        float barLeft = MUSIC_LEFT + timePaint.measureText(position) + TIME_GAP;
        float barRight = MUSIC_RIGHT - timePaint.measureText(duration) - TIME_GAP;
        canvas.drawText(position, MUSIC_LEFT, TIME_BASELINE, timePaint);
        canvas.drawText(duration, MUSIC_RIGHT - timePaint.measureText(duration), TIME_BASELINE, timePaint);
        canvas.drawRoundRect(new RectF(barLeft, BAR_TOP, barRight, BAR_BOTTOM), 2.5f, 2.5f, trackPaint);
        if (durationSeconds > 0 && positionSeconds >= 0) {
            float progress = Math.min(1f, (float) positionSeconds / durationSeconds);
            canvas.drawRoundRect(new RectF(barLeft, BAR_TOP, barLeft + (barRight - barLeft) * progress, BAR_BOTTOM),
                    2.5f, 2.5f, progressPaint);
        }
    }

    /** Center-crops the artwork to a square and maps it onto the rounded artwork area. */
    private BitmapShader createArtShader(Bitmap bitmap) {
        int side = Math.min(bitmap.getWidth(), bitmap.getHeight());
        float left = (bitmap.getWidth() - side) / 2f;
        float top = (bitmap.getHeight() - side) / 2f;
        BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix matrix = new Matrix();
        matrix.setRectToRect(new RectF(left, top, left + side, top + side),
                new RectF(MUSIC_LEFT, ART_TOP, MUSIC_LEFT + ART_SIZE, ART_TOP + ART_SIZE),
                Matrix.ScaleToFit.FILL);
        shader.setLocalMatrix(matrix);
        return shader;
    }

    /** The value on one or two lines with nothing cut off, or null when it does not fit that way. */
    private static String[] wrapWhole(String value, TextPaint paint, float width) {
        int fit = paint.breakText(value, true, width, null);
        if (fit >= value.length()) return new String[] {value, ""};
        int wordEnd = value.lastIndexOf(' ', fit);
        if (wordEnd <= 0) return null;
        String rest = value.substring(wordEnd).trim();
        if (paint.measureText(rest) > width) return null;
        return new String[] {value.substring(0, wordEnd).trim(), rest};
    }

    /** Wraps onto at most two lines at a word break. The second line is cut short with an ellipsis. */
    private static String[] wrap(String value, TextPaint paint, float width) {
        int fit = paint.breakText(value, true, width, null);
        if (fit >= value.length()) return new String[] {value, ""};
        int wordEnd = value.lastIndexOf(' ', fit);
        if (wordEnd <= 0) return new String[] {ellipsize(value, paint, width), ""};
        return new String[] {value.substring(0, wordEnd).trim(),
                ellipsize(value.substring(wordEnd).trim(), paint, width)};
    }

    private static String ellipsize(String value, TextPaint paint, float width) {
        return TextUtils.ellipsize(value, paint, width, TextUtils.TruncateAt.END).toString();
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
    }

    private static String formatTime(int seconds) {
        if (seconds < 0) return "--:--";
        int hours = seconds / 3600;
        int minutes = (seconds / 60) % 60;
        int remainder = seconds % 60;
        if (hours > 0) {
            return String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, remainder);
        }
        return String.format(java.util.Locale.US, "%d:%02d", minutes, remainder);
    }
}
