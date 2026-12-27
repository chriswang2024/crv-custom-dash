package com.crv.dash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.io.File;
import java.util.ArrayDeque;

/**
 * The cluster card: artwork, metadata and progress, drawn on an 800 x 480 logical canvas. With a
 * navigation banner it switches to SplitCard's two-card layout.
 */
final class ClusterView extends View {
    static final String NO_SONG = "No Media Playing";

    // Optional font of your own, added at build time from local/assets (see build.ps1). It is not in the repository.
    static final String PERSONAL_FONT_ASSET = "fonts/personal.otf";
    // The font the project ships with.
    private static final String DEFAULT_FONT_ASSET = "fonts/Inter-Bold.ttf";
    // Loaded once, the first time it is needed, and shared by the whole app.
    private static Typeface appTypeface;

    private static final float CENTER_X = 355;
    // Top edge of the card. Moved down from 20 to keep the card clear of the speedometer. Other edges are unchanged.
    private static final float PANEL_TOP = 30;
    private static final float PANEL_BOTTOM = 162;
    private static final float PANEL_LEFT = 140;
    private static final float PANEL_RIGHT = 570;
    // The factory Navigation page draws a "Turn by Turn" title above the cards and a perspective grid under them
    // (seen at x 128..572, y 162..207). This black area covers both, with some margin, in both layouts.
    private static final RectF PAGE_COVER = new RectF(100, 0, 700, 240);
    // Both layouts are drawn this far below their coordinates, to clear the speedometer (about 3 mm on the
    // cluster). The page cover does not move.
    private static final float CARD_DROP = 16;
    private static final float TEXT_WIDTH = 382;
    // Artwork is a 130 x 130 square at the top left of the card (x 140..270, y 30..160).
    // The art is drawn as one rounded rect with the shader.
    private static final float ART_LEFT = PANEL_LEFT;
    private static final float ART_TOP = PANEL_TOP;
    private static final float ART_SIZE = 130;
    private static final float ART_RIGHT = ART_LEFT + ART_SIZE;
    // Artwork corner radius as a fraction of its side, as on CarPlay's Now Playing screen (about 11 px on a 246 px cover).
    static final float ART_CORNER = 0.045f;
    private static final float ART_RADIUS = ART_SIZE * ART_CORNER;
    // Text column to the right of the artwork: 16 units after the art and 14 units before the card's right edge.
    private static final float COLUMN_LEFT_WITH_ART = ART_RIGHT + 16;
    private static final float COLUMN_RIGHT_WITH_ART = PANEL_RIGHT - 14;
    private static final float TEXT_CENTER_WITH_ART = (COLUMN_LEFT_WITH_ART + COLUMN_RIGHT_WITH_ART) / 2;
    private static final float TEXT_WIDTH_WITH_ART = COLUMN_RIGHT_WITH_ART - COLUMN_LEFT_WITH_ART;
    // Progress bar and time labels without artwork. These keep their earlier positions.
    private static final float BAR_LEFT_NO_ART = 223;
    private static final float BAR_RIGHT_NO_ART = 487;
    private static final float TIME_LEFT_NO_ART = 157;
    private static final float TIME_RIGHT_NO_ART = 553;
    // Space between a time label and the progress bar when artwork is shown.
    private static final float TIME_GAP = 8;
    // A short title grows to fill the card. One too long for a single line at a larger size stays at TITLE_MIN.
    private static final float TITLE_MIN = 26;
    private static final float TITLE_MAX = 44;
    // Album and artist are stacked upwards from the progress bar. The title is centered in the space left above them.
    private static final float LAST_BASELINE = 128;
    private static final float LINE_STEP = 21;
    private static final float PROGRESS_TOP = 141;
    // The font's capital height and descender depth, as fractions of the text size.
    private static final float CAP_HEIGHT = 0.70f;
    private static final float DESCENT = 0.20f;
    private static final float TITLE_PITCH = 1.12f;
    // The least space between the title's descenders and the capitals of the line below.
    private static final float TITLE_CLEARANCE = 5;
    // The part of the card that moves when the song changes. The progress row is drawn over it and stays put.
    private static final RectF SONG_AREA = new RectF(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM);
    private static final float SLIDE = 40;
    // New artwork takes a few seconds after the song changes. Its place is kept this long so the text does not jump.
    private static final long ART_WAIT_MS = 7000;
    // How long the source may report nothing before the card says so.
    private static final long EMPTY_WAIT_MS = 1500;
    static final int EMPTY_ART = 0xff1b232c;
    private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint artistPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint albumPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint timePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String firstLine = "";
    private String secondLine = "";
    private float titleBaseline;
    private float titlePitch;
    private String artist = "";
    private String album = "";
    private Bitmap artwork;
    private BitmapShader artShader;
    private final PlaybackProgress progress = new PlaybackProgress();
    // Decided once in setData() so the layout cannot change between setData() and onDraw().
    private boolean showArt;
    private final SplitCard splitCard;
    private final ClusterRange range;
    private final VolumeRow volume;
    private final SkipMotion skip;
    private SongReader.Song shownSong;
    private boolean started;
    private long emptySince;
    // Titles of the songs before this one, the latest last.
    private final ArrayDeque<String> earlierTitles = new ArrayDeque<>();
    // When to stop keeping the artwork's place, or 0 when it is not being kept.
    private long artWaitEnds;
    private NavCard navigation;
    private boolean compact;
    private final Paint calibration = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean showCalibration;
    private ClusterViewport viewport = new ClusterViewport(0, 0, false);

    ClusterView(Context context) {
        super(context);
        // The typeface is set on every paint before anything is measured.
        Typeface face = typeface(context);
        background.setColor(0xff000000);
        titlePaint.setColor(Color.WHITE);
        titlePaint.setTextSize(TITLE_MIN);
        titlePaint.setTypeface(face);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        artistPaint.setColor(0xffe3e7eb);
        artistPaint.setTextSize(18);
        artistPaint.setTypeface(face);
        artistPaint.setTextAlign(Paint.Align.CENTER);
        albumPaint.setColor(0xffa8b2bd);
        albumPaint.setTextSize(17);
        albumPaint.setTypeface(face);
        albumPaint.setTextAlign(Paint.Align.CENTER);
        timePaint.setColor(0xffc5d1dc);
        timePaint.setTextSize(15);
        timePaint.setTypeface(face);
        progressTrackPaint.setColor(0xff455361);
        progressPaint.setColor(0xffe8eef4);
        splitCard = new SplitCard(face);
        range = new ClusterRange(face);
        volume = new VolumeRow(this, face);
        skip = new SkipMotion(this);
    }

    void setRange(String reading) {
        if (range.set(reading)) invalidate();
    }

    void setCompact(boolean compact) {
        if (this.compact == compact) return;
        this.compact = compact;
        viewport = new ClusterViewport(getWidth(), getHeight(), compact);
        invalidate();
    }

    void showCalibration() {
        showCalibration = true;
        calibration.setColor(0xff81d4fa);
        calibration.setTextSize(15);
        calibration.setTextAlign(Paint.Align.CENTER);
        invalidate();
    }

    String diagnostic() {
        return "view=" + getWidth() + "x" + getHeight() + " scale=" + viewport.cardScale
                + " offset=" + viewport.cardX + "," + viewport.cardY + " visible=" + isShown()
                + " split=" + (navigation != null) + " hasSong=" + (shownSong != null)
                + " position=" + progress.positionText() + " duration=" + progress.durationText();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        viewport = new ClusterViewport(width, height, compact);
    }

    void showVolume(int value) {
        volume.show(value);
    }

    /** Takes a SkipFeedback action. */
    void showSkip(int action) {
        if (action == SkipFeedback.HELD) {
            skip.release();
        } else if (shownSong != null) {
            volume.cancel();
            skip.press(action, progress.fraction());
        }
    }

    /** Whether a skip is still waiting for its new song. */
    boolean isSkipping() {
        return skip.waiting();
    }

    /**
     * The app's typeface: the personal font if the build has one or an earlier build left one, else Inter Bold,
     * else the system bold sans-serif.
     */
    static Typeface typeface(Context context) {
        if (appTypeface == null) appTypeface = load(context, PERSONAL_FONT_ASSET);
        if (appTypeface == null) appTypeface = loadKept(context);
        if (appTypeface == null) appTypeface = load(context, DEFAULT_FONT_ASSET);
        if (appTypeface == null) appTypeface = Typeface.create("sans-serif", Typeface.BOLD);
        return appTypeface;
    }

    /** Where Updater keeps the personal font, which the public releases do not contain. */
    static File keptFont(Context context) {
        return new File(context.getFilesDir(), "personal.otf");
    }

    private static Typeface loadKept(Context context) {
        File font = keptFont(context);
        if (!font.isFile()) return null;
        try {
            return Typeface.createFromFile(font);
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static Typeface load(Context context, String asset) {
        try {
            return Typeface.createFromAsset(context.getAssets(), asset);
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** A null navigation card shows the single music card. */
    void setData(SongReader.Song song, NavCard nav) {
        long now = SystemClock.uptimeMillis();
        boolean pressed = skip.expectsSong();
        // The source can report nothing for a moment between two songs.
        if (song == null && shownSong != null) {
            if (emptySince == 0) emptySince = now;
            if (pressed || now - emptySince < EMPTY_WAIT_MS) song = shownSong;
        } else {
            emptySince = 0;
        }
        // Only a new title counts as a new song. The artist and album may follow it a moment later.
        boolean newSong = song != null && shownSong != null && !TextUtils.equals(song.title, shownSong.title);
        boolean changed = !sameSong(song, shownSong);
        boolean songTransition = newSong || (song == null) != (shownSong == null);
        boolean hasArtwork = song != null && song.artwork != null && !song.artwork.isRecycled();
        boolean artWaitOver = !changed && artWaitEnds != 0 && (hasArtwork || now >= artWaitEnds);
        boolean switched = (navigation != null) != (nav != null);
        // The two layouts put the song in different rectangles. An old slide would cover the directions.
        if (switched) skip.cancelSlide();
        boolean animate = started && (songTransition || artWaitOver) && !switched
                && skip.captureBefore(nav != null ? SplitCard.SONG_AREA : SONG_AREA, this::drawSong);
        if (changed) artWaitEnds = song != null && showArt && !hasArtwork ? now + ART_WAIT_MS : 0;
        else if (artWaitOver) artWaitEnds = 0;
        int slide = newSong ? slideDirection(song.title, pressed) : 0;
        if (newSong && pressed) skip.answer();
        // Previous restarts the song first, unless it has only just begun.
        if (!changed && pressed && skip.direction() == SkipFeedback.PREVIOUS && song != null
                && song.positionSeconds >= 0 && song.positionSeconds < progress.position()) skip.release();

        // Run the wait and skip logic even on identical polls. Only refit the text if its content or space changed.
        boolean moved = progress.update(song == null ? -1 : song.positionSeconds,
                song == null ? -1 : song.durationSeconds);
        Bitmap nextArtwork = hasArtwork ? song.artwork : null;
        boolean nextShowArt = hasArtwork || artWaitEnds != 0;
        boolean layoutChanged = !started || changed || switched || showArt != nextShowArt;
        if (!layoutChanged && artwork == nextArtwork && !moved && navigation == nav) return;
        shownSong = song;
        started = true;
        navigation = nav;
        showArt = nextShowArt;
        if (nextArtwork != artwork) {
            artwork = nextArtwork;
            artShader = artwork == null ? null : createArtShader(artwork);
        }
        if (nav != null) splitCard.setData(song, nav, showArt, layoutChanged);
        else if (layoutChanged) fitText(song);
        invalidate();
        if (animate) {
            skip.start(this::drawSong, slide, nav != null ? SplitCard.SLIDE : SLIDE, !changed && hasArtwork);
        }
    }

    /**
     * Which way the songs move. A wheel press says so. Otherwise returning to the song before this one, for
     * example with the phone's back button, counts as going back and anything else as moving on.
     */
    private int slideDirection(String title, boolean pressed) {
        boolean returning = title.equals(earlierTitles.peekLast());
        boolean back = pressed ? skip.direction() == SkipFeedback.PREVIOUS : returning;
        if (!back) {
            earlierTitles.addLast(shownSong.title);
            if (earlierTitles.size() > 20) earlierTitles.removeFirst();
        } else if (returning) {
            earlierTitles.removeLast();
        }
        return back ? SkipFeedback.PREVIOUS : SkipFeedback.NEXT;
    }

    private static boolean sameSong(SongReader.Song a, SongReader.Song b) {
        if (a == null || b == null) return a == b;
        return TextUtils.equals(a.title, b.title) && TextUtils.equals(a.artist, b.artist)
                && TextUtils.equals(a.album, b.album);
    }

    private void fitText(SongReader.Song song) {
        float textWidth = showArt ? TEXT_WIDTH_WITH_ART : TEXT_WIDTH;
        String title = song == null ? NO_SONG : clean(song.title);
        if (title.isEmpty()) title = NO_SONG;
        titlePaint.setTextSize(titleSize(title, textWidth));
        int fit = titlePaint.breakText(title, true, textWidth, null);
        if (fit >= title.length() || fit == 0) {
            firstLine = truncate(title, titlePaint, textWidth);
            secondLine = "";
        } else {
            int wordEnd = title.lastIndexOf(' ', fit);
            if (wordEnd > 0) {
                firstLine = title.substring(0, wordEnd).trim();
                secondLine = truncate(title.substring(wordEnd).trim(), titlePaint, textWidth);
            } else {
                firstLine = truncate(title, titlePaint, textWidth);
                secondLine = "";
            }
        }
        artist = truncate(song == null ? "" : clean(song.artist), artistPaint, textWidth);
        album = truncate(song == null ? "" : clean(song.album), albumPaint, textWidth);
        fitTitleHeight();
    }

    private float artistBaseline() {
        return album.isEmpty() ? LAST_BASELINE : LAST_BASELINE - LINE_STEP;
    }

    /** Keep the title's glyphs between the top of the cover and the line below. */
    private void fitTitleHeight() {
        float below = PROGRESS_TOP;
        if (!artist.isEmpty()) {
            below = artistBaseline() - artistPaint.getTextSize() * CAP_HEIGHT;
        } else if (!album.isEmpty()) {
            below = LAST_BASELINE - albumPaint.getTextSize() * CAP_HEIGHT;
        }
        Rect bounds = new Rect();
        for (float size = titlePaint.getTextSize(); size >= 1; size--) {
            titlePaint.setTextSize(size);
            titlePitch = secondLine.isEmpty() ? 0 : size * TITLE_PITCH;
            titlePaint.getTextBounds(firstLine, 0, firstLine.length(), bounds);
            float top = bounds.top - titlePitch;
            float bottom = bounds.bottom - titlePitch;
            if (!secondLine.isEmpty()) {
                titlePaint.getTextBounds(secondLine, 0, secondLine.length(), bounds);
                top = Math.min(top, bounds.top);
                bottom = Math.max(bottom, bounds.bottom);
            }
            float minBaseline = ART_TOP - top;
            float maxBaseline = below - TITLE_CLEARANCE - Math.max(size * DESCENT, bottom);
            float centered = (ART_TOP + below + size * CAP_HEIGHT + titlePitch) / 2;
            titleBaseline = Math.min(maxBaseline, Math.max(minBaseline, centered));
            if (minBaseline <= maxBaseline) return;
        }
    }

    /** The largest size at which the title fits on one line, or TITLE_MIN, where it may take two. */
    private float titleSize(String title, float width) {
        if (NO_SONG.equals(title)) return TITLE_MIN;
        for (float size = TITLE_MAX; size > TITLE_MIN; size--) {
            titlePaint.setTextSize(size);
            if (titlePaint.measureText(title) <= width) return size;
        }
        return TITLE_MIN;
    }

    /** Center-crops the artwork to a square and maps it onto the rounded artwork area. */
    private BitmapShader createArtShader(Bitmap bitmap) {
        int side = Math.min(bitmap.getWidth(), bitmap.getHeight());
        float left = (bitmap.getWidth() - side) / 2f;
        float top = (bitmap.getHeight() - side) / 2f;
        BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix matrix = new Matrix();
        matrix.setRectToRect(new RectF(left, top, left + side, top + side),
                new RectF(ART_LEFT, ART_TOP, ART_LEFT + ART_SIZE, ART_TOP + ART_SIZE),
                Matrix.ScaleToFit.FILL);
        shader.setLocalMatrix(matrix);
        return shader;
    }

    private String clean(String value) {
        return value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
    }

    private String truncate(String value, TextPaint paint, float width) {
        return TextUtils.ellipsize(value, paint, width, TextUtils.TruncateAt.END).toString();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.save();
        canvas.scale(viewport.xScale, viewport.yScale);
        canvas.drawRect(PAGE_COVER, background);
        range.draw(canvas);
        canvas.restore();
        canvas.save();
        canvas.translate(viewport.cardX, viewport.cardY);
        canvas.scale(viewport.cardScale, viewport.cardScale);
        canvas.translate(0, CARD_DROP);
        if (navigation != null) {
            splitCard.draw(canvas, volume, skip, progress);
        } else {
            canvas.drawRoundRect(new RectF(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM), 22, 22, background);
            if (!skip.drawSong(canvas)) drawSong(canvas);
            drawProgress(canvas);
        }
        canvas.restore();
        if (showCalibration) drawCalibration(canvas);
    }

    private void drawCalibration(Canvas canvas) {
        canvas.save();
        canvas.scale(viewport.xScale, viewport.yScale);
        for (int x = 125; x < PAGE_COVER.right; x += 50) {
            String label = String.valueOf(x);
            canvas.drawText(label, x, 29, calibration);
            canvas.drawText(label, x, 223, calibration);
        }
        canvas.restore();
    }

    /** The artwork, title, artist and album, in whichever layout is showing. */
    private void drawSong(Canvas canvas) {
        if (navigation != null) {
            splitCard.drawSong(canvas);
            return;
        }
        boolean hasArt = showArt;
        // The recycled check only prevents drawing a dead bitmap. The layout still follows showArt.
        if (hasArt && artwork != null && !artwork.isRecycled() && artShader != null) {
            // Filling a rounded rect with the bitmap shader gives anti-aliased corners on API 17.
            artPaint.setShader(artShader);
            canvas.drawRoundRect(new RectF(ART_LEFT, ART_TOP, ART_RIGHT, ART_TOP + ART_SIZE),
                    ART_RADIUS, ART_RADIUS, artPaint);
            artPaint.setShader(null);
        } else if (hasArt) {
            artPaint.setColor(EMPTY_ART);
            canvas.drawRoundRect(new RectF(ART_LEFT, ART_TOP, ART_RIGHT, ART_TOP + ART_SIZE),
                    ART_RADIUS, ART_RADIUS, artPaint);
            artPaint.setColor(Color.BLACK);
        }
        float textCenter = hasArt ? TEXT_CENTER_WITH_ART : CENTER_X;
        // A missing artist or album lets the lines above move down, so there is no hole above the progress bar.
        if (!album.isEmpty()) canvas.drawText(album, textCenter, LAST_BASELINE, albumPaint);
        if (!artist.isEmpty()) canvas.drawText(artist, textCenter, artistBaseline(), artistPaint);
        canvas.drawText(firstLine, textCenter, titleBaseline - titlePitch, titlePaint);
        if (!secondLine.isEmpty()) canvas.drawText(secondLine, textCenter, titleBaseline, titlePaint);
    }

    private void drawProgress(Canvas canvas) {
        boolean hasArt = showArt;
        float timeLeft = hasArt ? COLUMN_LEFT_WITH_ART : TIME_LEFT_NO_ART;
        float timeRight = hasArt ? COLUMN_RIGHT_WITH_ART : TIME_RIGHT_NO_ART;
        int alpha = volume.draw(canvas, timeLeft, timeRight, 143.5f,
                Math.min(hasArt ? 40 : 66, (timeRight - timeLeft) / 4));
        if (alpha == 0) return;
        // Progress sits directly under the album name. With artwork, the times sit at the ends of the
        // text column and the bar fills the space between them on the same line.
        String positionText = progress.positionText();
        String durationText = progress.durationText();
        float barLeft = BAR_LEFT_NO_ART;
        float barRight = BAR_RIGHT_NO_ART;
        if (hasArt) {
            barLeft = timeLeft + timePaint.measureText(positionText) + TIME_GAP;
            barRight = timeRight - timePaint.measureText(durationText) - TIME_GAP;
        }
        alpha = alpha * skip.drawRow(canvas, positionText, durationText, timeLeft, timeRight, barLeft, barRight,
                141, 146, 151, timePaint) / 255;
        if (alpha == 0) return;
        timePaint.setAlpha(alpha);
        progressTrackPaint.setAlpha(alpha);
        progressPaint.setAlpha(alpha);
        timePaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(positionText, timeLeft, 151, timePaint);
        timePaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(durationText, timeRight, 151, timePaint);
        canvas.drawRoundRect(new RectF(barLeft, 141, barRight, 146), 2.5f, 2.5f,
                progressTrackPaint);
        float fraction = progress.fraction();
        if (fraction > 0) {
            canvas.drawRoundRect(new RectF(barLeft, 141,
                    barLeft + (barRight - barLeft) * fraction, 146), 2.5f, 2.5f, progressPaint);
        }
    }
}
