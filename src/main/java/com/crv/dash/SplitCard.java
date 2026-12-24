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
    private static final float NAV_BOTTOM = PANEL_BOTTOM - 10;
    private static final float NAV_BOTTOM_WITH_RANGE = 134;
    // With a distance: arrow and distance on top, street below.
    private static final float ICON_TOP = 46;
    private static final float ICON_SIZE = 58;
    private static final float STREET_TOP = 122;
    // Wrapped instructions and the next turn can share the available height with a smaller header.
    private static final float TALL_ICON_TOP = 40;
    private static final float TALL_ICON_SIZE = 46;
    private static final float TALL_STREET_TOP = 92;
    // Words only ("Proceed to the route"): arrow on the left, words beside it.
    private static final float WORDS_ICON_SIZE = 52;
    private static final float WORDS_CENTER = 108;
    private static final float LINE_GAP = 5;
    // Scale from CarPlay's pixels to the card. The multi-view distance is drawn smaller by CarPlay.
    private static final float TEXT_SCALE = 0.85f;
    private static final float FULL_DISTANCE_SCALE = 1.0f;
    private static final float MULTI_DISTANCE_SCALE = 1.2f;

    // Music side.
    static final float MUSIC_LEFT = 368;
    static final float MUSIC_RIGHT = 600;
    private static final float ART_TOP = 62;
    private static final float ART_SIZE = 68;
    // Rounder than the single card's artwork, as on CarPlay's multi-view screen (about 15 px on a 139 px cover).
    private static final float ART_CORNER = 0.11f;
    private static final float ART_RADIUS = ART_SIZE * ART_CORNER;
    private static final float TEXT_LEFT_WITH_ART = MUSIC_LEFT + ART_SIZE + 10;
    // The part that moves when the song changes. The slide is short, to stay clear of the directions.
    static final RectF SONG_AREA = new RectF(MUSIC_LEFT, 56, MUSIC_RIGHT + 2, 138);
    static final float SLIDE = 22;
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
    private final Paint nextTurnRule = new Paint(Paint.ANTI_ALIAS_FLAG);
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
    // Also true while an empty square keeps the place of artwork that has not arrived.
    private boolean showArt;

    SplitCard(Typeface face) {
        background.setColor(0xff000000);
        nextTurnRule.setColor(0xff455361);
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

    void setData(SongReader.Song song, NavCard card, boolean artSpace, boolean layoutChanged) {
        nav = card;
        showArt = artSpace;
        Bitmap next = song == null || song.artwork == null || song.artwork.isRecycled() ? null : song.artwork;
        if (next != artwork) {
            artwork = next;
            artShader = artwork == null ? null : createArtShader(artwork);
        }
        if (!layoutChanged) return;
        float width = MUSIC_RIGHT - textLeft();
        String name = song == null ? "" : clean(song.title);
        artist = ellipsize(song == null ? "" : clean(song.artist), artistPaint, width);
        fitTitle(name, width);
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
        return showArt ? TEXT_LEFT_WITH_ART : MUSIC_LEFT;
    }

    void draw(Canvas canvas, VolumeRow volume, SkipMotion skip, PlaybackProgress progress, ClusterRange range) {
        if (nav == null) return;
        canvas.drawRoundRect(new RectF(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM), RADIUS, RADIUS,
                background);
        boolean footer = range.has(RangePlacement.BOTTOM_RIGHT);
        boolean underDirections = range.has(RangePlacement.UNDER_DIRECTIONS);
        // The bottom right range sits under the music, so only "Under directions" takes room from this column.
        if (underDirections && (nav.lanes != null || nav.nextTurn != null)) {
            // Fit the whole guidance column, including lanes and the next turn, above the range row.
            canvas.save();
            float scale = (NAV_BOTTOM_WITH_RANGE - PANEL_TOP) / (NAV_BOTTOM - PANEL_TOP);
            canvas.scale(scale, scale, NAV_LEFT, PANEL_TOP);
            drawNavigation(canvas, NAV_BOTTOM);
            canvas.restore();
        } else {
            drawNavigation(canvas, underDirections ? NAV_BOTTOM_WITH_RANGE : NAV_BOTTOM);
        }
        canvas.save();
        if (footer) canvas.translate(0, -20);
        if (!skip.drawSong(canvas)) drawSong(canvas);
        drawProgress(canvas, volume, skip, progress, range);
        canvas.restore();
        if (footer) range.drawFooter(canvas, MUSIC_RIGHT);
        if (underDirections) range.drawUnderDirections(canvas, NAV_LEFT);
    }

    private void drawNavigation(Canvas canvas, float bottom) {
        int count = nav.lines.length;
        boolean reserveRange = bottom == NAV_BOTTOM_WITH_RANGE;
        if (nav.nextTurn != null) {
            float scale = Math.min(0.82f, Math.min(NAV_WIDTH / nav.nextTurn.getWidth(),
                    32f / nav.nextTurn.getHeight()));
            float top = bottom - nav.nextTurn.getHeight() * scale;
            canvas.drawRoundRect(new RectF(NAV_LEFT, top - 5, NAV_RIGHT, top - 4), 0.5f, 0.5f, nextTurnRule);
            navPaint.setAlpha(210);
            draw(canvas, nav.nextTurn, NAV_LEFT, top, scale);
            navPaint.setAlpha(255);
            bottom = top - 9;
        }

        if (nav.lanes != null) {
            float top = TALL_ICON_TOP;
            float laneHeight = count > 1 ? 28 : 33;
            float scale = Math.min(NAV_WIDTH / nav.lanes.getWidth(), laneHeight / nav.lanes.getHeight());
            draw(canvas, nav.lanes, NAV_LEFT, top, scale);
            top += nav.lanes.getHeight() * scale + 5;
            float distance = Math.min(NAV_WIDTH / nav.headline.getWidth(), 26f / nav.headline.getHeight());
            draw(canvas, nav.headline, NAV_LEFT, top, distance);
            drawLines(canvas, NAV_LEFT, top + nav.headline.getHeight() * distance + 6, bottom, false);
        } else if (nav.headline != null) {
            boolean compact = reserveRange || count > 2 || (nav.nextTurn != null && count > 1);
            float iconTop = compact ? TALL_ICON_TOP : ICON_TOP;
            float iconSize = compact ? TALL_ICON_SIZE : ICON_SIZE;
            float streetTop = compact ? TALL_STREET_TOP : STREET_TOP;
            float distanceLeft = NAV_LEFT + iconSize + 12;
            drawFitted(canvas, nav.icon, NAV_LEFT, iconTop, iconSize);
            float scale = nav.multiView ? MULTI_DISTANCE_SCALE : FULL_DISTANCE_SCALE;
            scale = Math.min(scale, (NAV_RIGHT - distanceLeft) / nav.headline.getWidth());
            scale = Math.min(scale, iconSize / nav.headline.getHeight());
            float top = iconTop + (iconSize - nav.headline.getHeight() * scale) / 2;
            draw(canvas, nav.headline, distanceLeft, top, scale);
            drawLines(canvas, NAV_LEFT, streetTop, bottom, false);
        } else {
            float left = NAV_LEFT;
            if (nav.icon != null) {
                drawFitted(canvas, nav.icon, NAV_LEFT, WORDS_CENTER - WORDS_ICON_SIZE / 2, WORDS_ICON_SIZE);
                left += WORDS_ICON_SIZE + 10;
            }
            drawLines(canvas, left, ICON_TOP, bottom, true);
        }
    }

    /** Fit all wrapped rows, including a standalone route shield, inside the navigation column. */
    private void drawLines(Canvas canvas, float left, float top, float bottom, boolean centered) {
        if (nav.lines.length == 0) return;
        float widest = 1;
        float totalHeight = 0;
        for (Bitmap line : nav.lines) {
            widest = Math.max(widest, line.getWidth());
            totalHeight += line.getHeight();
        }
        float gaps = (nav.lines.length - 1) * LINE_GAP;
        float scale = Math.min(TEXT_SCALE,
                Math.min((NAV_RIGHT - left) / widest, (bottom - top - gaps) / totalHeight));
        if (centered) {
            float center = Math.min(WORDS_CENTER, (top + bottom) / 2);
            top = Math.max(top, center - (totalHeight * scale + gaps) / 2);
        }
        for (Bitmap line : nav.lines) {
            draw(canvas, line, left, top, scale);
            top += line.getHeight() * scale + LINE_GAP;
        }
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

    void drawSong(Canvas canvas) {
        if (artwork != null && !artwork.isRecycled() && artShader != null) {
            artPaint.setShader(artShader);
            canvas.drawRoundRect(new RectF(MUSIC_LEFT, ART_TOP, MUSIC_LEFT + ART_SIZE, ART_TOP + ART_SIZE),
                    ART_RADIUS, ART_RADIUS, artPaint);
            artPaint.setShader(null);
        } else if (showArt) {
            artPaint.setColor(ClusterView.EMPTY_ART);
            canvas.drawRoundRect(new RectF(MUSIC_LEFT, ART_TOP, MUSIC_LEFT + ART_SIZE, ART_TOP + ART_SIZE),
                    ART_RADIUS, ART_RADIUS, artPaint);
            artPaint.setColor(0xff000000);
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
    }

    private void drawProgress(Canvas canvas, VolumeRow volume, SkipMotion skip, PlaybackProgress progress,
            ClusterRange range) {
        float right = range.drawBesidePlayback(canvas, MUSIC_RIGHT, TIME_BASELINE);
        int alpha = volume.draw(canvas, MUSIC_LEFT, right, (BAR_TOP + BAR_BOTTOM) / 2,
                Math.min(34, (right - MUSIC_LEFT) / 4));
        if (alpha == 0) return;
        String position = progress.positionText();
        String duration = progress.durationText();
        if (range.has(RangePlacement.BESIDE_PLAYBACK)) {
            float room = (right - MUSIC_LEFT - 2 * TIME_GAP - 16) / 2;
            position = ellipsize(position, timePaint, room);
            duration = ellipsize(duration, timePaint, room);
        }
        float durationWidth = timePaint.measureText(duration);
        float barLeft = MUSIC_LEFT + timePaint.measureText(position) + TIME_GAP;
        float barRight = right - durationWidth - TIME_GAP;
        alpha = alpha * skip.drawRow(canvas, position, duration, MUSIC_LEFT, right, barLeft, barRight,
                BAR_TOP, BAR_BOTTOM, TIME_BASELINE, timePaint) / 255;
        timePaint.setTextAlign(Paint.Align.LEFT);
        if (alpha == 0) return;
        timePaint.setAlpha(alpha);
        trackPaint.setAlpha(alpha);
        progressPaint.setAlpha(alpha);
        canvas.drawText(position, MUSIC_LEFT, TIME_BASELINE, timePaint);
        canvas.drawText(duration, right - durationWidth, TIME_BASELINE, timePaint);
        canvas.drawRoundRect(new RectF(barLeft, BAR_TOP, barRight, BAR_BOTTOM), 2.5f, 2.5f, trackPaint);
        float fraction = progress.fraction();
        if (fraction > 0) {
            canvas.drawRoundRect(new RectF(barLeft, BAR_TOP, barLeft + (barRight - barLeft) * fraction, BAR_BOTTOM),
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
}
