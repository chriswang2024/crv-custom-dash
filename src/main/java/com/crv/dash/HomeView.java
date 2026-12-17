package com.crv.dash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/** Draws the launcher tiles, page controls and now-playing artwork inside Dashi Home. */
final class HomeView extends View {
    static final int WIDTH = 800, HEIGHT = 480;

    private static final int BACKDROP = 0xff080808, CARD = 0xff1c1c1e, CARD_EDGE = 0x1fffffff;
    private static final int CARD_PRESSED = 0xff2c2c2e;
    private static final int CONTROL = 0xff343437, CONTROL_PRESSED = 0xff48484a, WHITE = 0xffffffff, INK = 0xff0a0a0c;
    private static final int QUIET = 0xff98989f, DIM = 0xff636366, ARROW = 0xff48484a, SOFT_WHITE = 0xfff2f2f7;
    private static final int DOT = 0xff505050;
    private static final int[] ICON_COLORS = {0xffff375f, 0xff30d158, 0xff0a84ff, 0xff8e8e93, 0xff5e5ce6, WHITE};
    private static final String[] NAMES = {"Audio", "Phone", "Info", "Settings", "HondaLink", "CarPlay"};
    private static final int MUSIC = 0, PHONE = 1, INFO = 2, GEAR = 3, LINK = 4, CARPLAY = 5, GAUGE = 6, GRID = 7;
    private static final int[] TILE_GLYPHS = {MUSIC, PHONE, INFO, GEAR, LINK, CARPLAY};

    /** Cards sit 2 px inside their touch targets. */
    private static final float CARD_INSET = 2, CARD_WIDTH = 324, CARD_HEIGHT = 72, CARD_RADIUS = 24;
    private static final float ICON_LEFT = 14, ICON_SIZE = 54, ICON_RADIUS = 15, LABEL_LEFT = 84;
    private static final int CARPLAY_ON = 0xffc7c7cc, CARPLAY_OFF = 0xff3a3a3c, CARPLAY_OFF_GLYPH = 0xff8e8e93;
    private static final int GREEN = 0xff30d158;
    /** The cover and the song beside it, as one group centered along the bottom between the two round buttons. */
    private static final float ART_SIZE = 56, ART_RADIUS = 11, ART_GAP = 14, SONG_MAX = 400, CENTER = 400;
    private static final long PRESS_MS = 140;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint picture = new Paint();
    private final RectF box = new RectF();
    private final Path path = new Path();
    private final Path phone = svg("M6.62 10.79c1.44 2.83 3.76 5.14 6.59 6.59l2.2-2.2c.27-.27.67-.36 1.02-.24 1.12.37 "
            + "2.33.57 3.57.57.55 0 1 .45 1 1V20c0 .55-.45 1-1 1-9.39 0-17-7.61-17-17 0-.55.45-1 1-1h3.5c.55 0 1 .45 "
            + "1 1 0 1.25.2 2.45.57 3.57.11.35.03.74-.25 1.02l-2.2 2.2z");
    /** Everything that never changes, drawn once. */
    private final Bitmap still = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
    private int page = HomeLayout.LAST_PAGE;
    private int projection = LauncherPlatform.UNKNOWN;
    private String title = "", artist = "";
    /** How wide the title or the artist is, whichever is longer. */
    private float songWidth;
    /** The cover, already cut to size and rounded, and the one it was made from. */
    private Bitmap cover, coverSource;
    // Each glides toward its target: 0 is off and 1 is on.
    private final float[] pressLit = new float[HomeLayout.CONTROLS];
    private final long[] pressUntil = new long[HomeLayout.CONTROLS];
    private float songLit;
    private long lastFrame;

    HomeView(Context context, Typeface face) {
        super(context);
        text.setTypeface(face);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        drawStill(new Canvas(still));
    }

    void setPage(int page) {
        if (this.page == page) return;
        this.page = page;
        java.util.Arrays.fill(pressLit, 0);
        java.util.Arrays.fill(pressUntil, 0);
        songLit = 0;
        lastFrame = 0;
        drawStill(new Canvas(still));
        invalidate();
    }

    void setProjection(int type) {
        if (projection == type) return;
        projection = type;
        drawStill(new Canvas(still));
        invalidate();
    }

    /** Shows a press at once. `control` is a HomeLayout tile or button. */
    void press(int control) {
        if (control < 0 || control >= pressUntil.length) return;
        pressUntil[control] = SystemClock.uptimeMillis() + PRESS_MS;
        invalidate();
    }

    /**
     * The song that is playing or paused, with its cover, or nothing when `newTitle` is null or empty. The cover can
     * be null, and the same bitmap object is not cut down again.
     */
    void setSong(String newTitle, String newArtist, Bitmap art) {
        String shownTitle = fit(newTitle == null ? "" : newTitle.trim(), 20);
        String shownArtist = fit(newArtist == null ? "" : newArtist.trim(), 16);
        boolean changed = false;
        if (art != coverSource) {
            coverSource = art;
            cover = art == null ? null : round(art);
            changed = true;
        }
        if (!shownTitle.equals(title) || !shownArtist.equals(artist)) {
            // A different song fades in again rather than changing words under the eye.
            if (!shownTitle.equals(title)) songLit = 0;
            title = shownTitle;
            artist = shownArtist;
            text.setTextSize(20);
            float titleWidth = text.measureText(title);
            text.setTextSize(16);
            songWidth = Math.max(titleWidth, text.measureText(artist));
            changed = true;
        }
        if (changed) invalidate();
    }

    /** The cover cut to a square from the middle, with rounded corners. */
    private static Bitmap round(Bitmap art) {
        int side = Math.min(art.getWidth(), art.getHeight());
        Bitmap square = Bitmap.createBitmap(art, (art.getWidth() - side) / 2, (art.getHeight() - side) / 2, side, side);
        int size = Math.round(ART_SIZE);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Canvas c = new Canvas(out);
        c.drawRoundRect(new RectF(0, 0, size, size), ART_RADIUS, ART_RADIUS, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        c.drawBitmap(square, null, new RectF(0, 0, size, size), paint);
        return out;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.save();
        canvas.scale(getWidth() / (float) WIDTH, getHeight() / (float) HEIGHT);
        long now = SystemClock.uptimeMillis();
        float seconds = lastFrame == 0 ? 0.016f : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        boolean moving = glide(seconds, now);

        canvas.drawBitmap(still, 0, 0, null);
        for (int control = 0; control < HomeLayout.CONTROLS; control++)
            if (pressLit[control] > 0.003f) drawPressed(canvas, control, pressLit[control]);
        if (page == HomeLayout.LAST_PAGE) drawSong(canvas);
        canvas.restore();

        if (moving) {
            postInvalidateOnAnimation();
        } else {
            lastFrame = 0;
            long next = Long.MAX_VALUE;
            for (long until : pressUntil) if (until > now) next = Math.min(next, until);
            if (next != Long.MAX_VALUE) postInvalidateDelayed(next - now + 1);
        }
    }

    /** Moves everything a step closer to where it belongs. Returns whether anything still has some way to go. */
    private boolean glide(float seconds, long now) {
        float in = 1 - (float) Math.exp(-34 * seconds), out = 1 - (float) Math.exp(-12 * seconds);
        float slow = 1 - (float) Math.pow(0.0003, seconds);
        boolean moving = false;
        for (int control = 0; control < pressLit.length; control++) {
            float goal = now < pressUntil[control] ? 1 : 0;
            pressLit[control] = approach(pressLit[control], goal, goal > pressLit[control] ? in : out);
            moving |= pressLit[control] != goal;
        }
        float songGoal = title.isEmpty() ? 0 : 1;
        songLit = approach(songLit, songGoal, slow);
        return moving | songLit != songGoal;
    }

    private void drawStill(Canvas c) {
        c.drawColor(BACKDROP);
        if (page == HomeLayout.LAST_PAGE) {
            for (int tile = 0; tile < HomeLayout.TILES; tile++) drawTile(c, tile, 0);
            for (int i = 0; i < 2; i++) drawRound(c, i, 0);
        } else if (page == HomeLayout.LAST_PAGE - 1) {
            drawTile(c, HomeLayout.AUDIO, 0);
        }
        if (page > 0) drawPageArrow(c, false);
        if (page < HomeLayout.LAST_PAGE) drawPageArrow(c, true);
        for (int index = 0; index < HomeLayout.PAGES; index++) {
            boolean selected = index == page;
            fill.setColor(selected ? WHITE : DOT);
            c.drawCircle(HomeLayout.dotX(index) + 0.5f, HomeLayout.DOTS_Y + 0.5f, selected ? 4.5f : 4, fill);
        }
    }

    private void drawPageArrow(Canvas c, boolean next) {
        c.save();
        if (next) c.scale(-1, 1, WIDTH / 2f, 262);
        line.setStrokeWidth(2.4f);
        line.setColor(ARROW);
        path.reset();
        path.moveTo(27.7f, 254.7f);
        path.lineTo(20.4f, 262);
        path.lineTo(27.7f, 269.3f);
        c.drawPath(path, line);
        c.restore();
    }

    /** One tile: a card, a colored icon at the left and the name beside it. `lit` is how far it is pressed. */
    private void drawTile(Canvas c, int tile, float lit) {
        float left = HomeLayout.tileLeft(tile) + CARD_INSET, top = HomeLayout.tileTop(tile) + CARD_INSET;
        c.save();
        float scale = 1 - 0.015f * lit;
        c.scale(scale, scale, left + CARD_WIDTH / 2, top + CARD_HEIGHT / 2);
        box.set(left, top, left + CARD_WIDTH, top + CARD_HEIGHT);
        fill.setColor(BubbleView.mix(CARD, CARD_PRESSED, lit));
        c.drawRoundRect(box, CARD_RADIUS, CARD_RADIUS, fill);
        box.inset(0.5f, 0.5f);
        line.setStrokeWidth(1);
        line.setColor(CARD_EDGE);
        c.drawRoundRect(box, CARD_RADIUS, CARD_RADIUS, line);
        float iconTop = top + (CARD_HEIGHT - ICON_SIZE) / 2;
        box.set(left + ICON_LEFT, iconTop, left + ICON_LEFT + ICON_SIZE, iconTop + ICON_SIZE);
        boolean projectionTile = tile == HomeLayout.CARPLAY;
        boolean connected = projection > LauncherPlatform.DISCONNECTED;
        boolean instruments = page == HomeLayout.LAST_PAGE - 1;
        String label = instruments ? "Instrument Panel"
                : projectionTile ? LauncherPlatform.projectionLabel(projection) : NAMES[tile];
        float labelSize = 24;
        text.setTextSize(labelSize);
        float available = CARD_WIDTH - LABEL_LEFT - 14;
        labelSize *= Math.min(1, available / text.measureText(label));
        fill.setColor(instruments ? ICON_COLORS[HomeLayout.INFO]
                : projectionTile ? (connected ? CARPLAY_ON : CARPLAY_OFF) : ICON_COLORS[tile]);
        c.drawRoundRect(box, ICON_RADIUS, ICON_RADIUS, fill);
        glyph(c, instruments ? GAUGE : TILE_GLYPHS[tile], box.centerX(), box.centerY(), 30,
                projectionTile ? (connected ? INK : CARPLAY_OFF_GLYPH) : WHITE);
        if (projectionTile && projection != LauncherPlatform.UNKNOWN) {
            // The name, and under it whether a phone is connected.
            write(c, label, left + LABEL_LEFT, top + 33, labelSize, connected ? WHITE : QUIET, Paint.Align.LEFT);
            write(c, connected ? "Connected" : "Not connected", left + LABEL_LEFT, top + 55, 16,
                    connected ? GREEN : QUIET, Paint.Align.LEFT);
        } else {
            write(c, label, left + LABEL_LEFT, top + CARD_HEIGHT / 2 + 8.5f, labelSize, WHITE, Paint.Align.LEFT);
        }
        c.restore();
    }

    /** Dashi (0) and the app list (1). */
    private void drawRound(Canvas c, int which, float lit) {
        float x = which == 0 ? HomeLayout.DASHI_X : HomeLayout.APPS_X;
        fill.setColor(BubbleView.mix(CONTROL, CONTROL_PRESSED, lit));
        c.drawCircle(x, HomeLayout.ROUND_Y, HomeLayout.ROUND_RADIUS, fill);
        glyph(c, which == 0 ? GAUGE : GRID, x, HomeLayout.ROUND_Y, 28, 0xffe5e5ea);
    }

    private void drawPressed(Canvas c, int control, float lit) {
        if (control < HomeLayout.TILES) {
            // The card shrinks a little, so wipe the full-size one first.
            float left = HomeLayout.tileLeft(control) + CARD_INSET, top = HomeLayout.tileTop(control) + CARD_INSET;
            fill.setColor(BACKDROP);
            c.drawRect(left - 1, top - 1, left + CARD_WIDTH + 1, top + CARD_HEIGHT + 1, fill);
            drawTile(c, control, lit);
        } else {
            drawRound(c, control - HomeLayout.DASHI, lit);
        }
    }

    /** The cover with the title and artist beside it, the two together centered. */
    private void drawSong(Canvas c) {
        if (songLit <= 0.003f || title.isEmpty()) return;
        float left = CENTER - (ART_SIZE + ART_GAP + songWidth) / 2, top = HomeLayout.ROUND_Y - ART_SIZE / 2;
        if (cover != null) {
            picture.setAlpha(Math.round(255 * songLit));
            c.drawBitmap(cover, left, top, picture);
        } else {
            box.set(left, top, left + ART_SIZE, top + ART_SIZE);
            fill.setColor(BubbleView.fade(CONTROL, songLit));
            c.drawRoundRect(box, ART_RADIUS, ART_RADIUS, fill);
            glyph(c, MUSIC, left + ART_SIZE / 2, HomeLayout.ROUND_Y, 26, BubbleView.fade(DIM, songLit));
        }
        float words = left + ART_SIZE + ART_GAP;
        write(c, title, words, 381, 20, BubbleView.fade(SOFT_WHITE, songLit), Paint.Align.LEFT);
        if (!artist.isEmpty()) write(c, artist, words, 404, 16, BubbleView.fade(QUIET, songLit), Paint.Align.LEFT);
    }

    // ----- the symbols, drawn on a 24 x 24 grid -----

    private void glyph(Canvas c, int which, float centerX, float centerY, float size, int color) {
        c.save();
        c.translate(centerX - size / 2, centerY - size / 2);
        c.scale(size / 24, size / 24);
        fill.setColor(color);
        line.setColor(color);
        fill.setStyle(Paint.Style.FILL);
        switch (which) {
            case MUSIC:
                box.set(8.6f, 5, 10.6f, 18.2f);
                c.drawRect(box, fill);
                box.set(17.6f, 3, 19.6f, 16.2f);
                c.drawRect(box, fill);
                path.reset();
                path.moveTo(8.6f, 5);
                path.lineTo(19.6f, 3);
                path.lineTo(19.6f, 6.8f);
                path.lineTo(8.6f, 8.8f);
                path.close();
                c.drawPath(path, fill);
                box.set(3.4f, 15.4f, 10.2f, 21);
                c.drawOval(box, fill);
                box.set(12.4f, 13.4f, 19.2f, 19);
                c.drawOval(box, fill);
                break;
            case PHONE:
                c.drawPath(phone, fill);
                break;
            case INFO:
                path.reset();
                path.setFillType(Path.FillType.EVEN_ODD);
                path.addCircle(12, 12, 10.5f, Path.Direction.CW);
                path.addCircle(12, 7.4f, 1.7f, Path.Direction.CW);
                box.set(10.7f, 11.9f, 13.3f, 18);
                path.addRoundRect(box, 1.3f, 1.3f, Path.Direction.CW);
                c.drawPath(path, fill);
                path.setFillType(Path.FillType.WINDING);
                break;
            case GEAR:
                path.reset();
                path.setFillType(Path.FillType.EVEN_ODD);
                for (int i = 0; i < 8; i++) {
                    float a = i * 45;
                    polar(a - 21, 7.9f, i == 0);
                    polar(a - 10, 10.9f, false);
                    polar(a + 10, 10.9f, false);
                    polar(a + 21, 7.9f, false);
                }
                path.close();
                path.addCircle(12, 12, 3.4f, Path.Direction.CW);
                c.drawPath(path, fill);
                path.setFillType(Path.FillType.WINDING);
                break;
            case LINK:
                // Two links of a chain, turned a quarter to the side.
                line.setStrokeWidth(2.2f);
                c.translate(12, 12);
                c.rotate(-45);
                box.set(-9.4f, -3.7f, 1.4f, 3.7f);
                c.drawRoundRect(box, 3.7f, 3.7f, line);
                box.set(-1.4f, -3.7f, 9.4f, 3.7f);
                c.drawRoundRect(box, 3.7f, 3.7f, line);
                break;
            case CARPLAY:
                line.setStrokeWidth(2);
                box.set(2.5f, 2.5f, 21.5f, 21.5f);
                c.drawRoundRect(box, 5, 5, line);
                path.reset();
                path.moveTo(10, 8.2f);
                path.lineTo(10, 15.8f);
                path.lineTo(16.2f, 12);
                path.close();
                c.drawPath(path, fill);
                line.setStrokeWidth(1.6f);
                c.drawPath(path, line);
                break;
            case GAUGE:
                line.setStrokeWidth(2.2f);
                box.set(2.8f, 2.8f, 21.2f, 21.2f);
                c.drawArc(box, 137, 266, false, line);
                c.drawLine(12, 13.4f, 16.4f, 8.4f, line);
                c.drawCircle(12, 13.6f, 1.9f, fill);
                break;
            default:
                for (float y : new float[] {4, 10, 16}) {
                    for (float x : new float[] {4, 10, 16}) {
                        box.set(x, y, x + 4, y + 4);
                        c.drawRoundRect(box, 1.2f, 1.2f, fill);
                    }
                }
        }
        c.restore();
    }

    /** A point of the gear, at an angle from straight up and a distance from the middle. */
    private void polar(float degrees, float radius, boolean first) {
        double a = Math.toRadians(degrees);
        float x = 12 + radius * (float) Math.sin(a), y = 12 - radius * (float) Math.cos(a);
        if (first) path.moveTo(x, y);
        else path.lineTo(x, y);
    }

    /** Cuts the text short with an ellipsis so that it fits on the line under the tiles. */
    private String fit(String words, float size) {
        text.setTextSize(size);
        int fits = text.breakText(words, true, SONG_MAX, null);
        return fits >= words.length() ? words : words.substring(0, Math.max(0, fits - 1)).trim() + "…";
    }

    private void write(Canvas c, String words, float x, float baseline, float size, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTextAlign(align);
        text.setColor(color);
        c.drawText(words, x, baseline, text);
    }

    private static float approach(float value, float goal, float k) {
        float next = value + (goal - value) * k;
        return Math.abs(goal - next) < 0.004f ? goal : next;
    }

    /** A path from the commands of an SVG path: M, L, H, V, C and Z, absolute and relative. */
    private static Path svg(String d) {
        Path p = new Path();
        float x = 0, y = 0, startX = 0, startY = 0;
        char command = 'M';
        float[] n = new float[6];
        int i = 0;
        while (true) {
            while (i < d.length() && (d.charAt(i) == ' ' || d.charAt(i) == ',')) i++;
            if (i >= d.length()) break;
            if (Character.isLetter(d.charAt(i))) {
                command = d.charAt(i++);
                if (command == 'z' || command == 'Z') {
                    p.close();
                    x = startX;
                    y = startY;
                    continue;
                }
            }
            char upper = Character.toUpperCase(command);
            int count = upper == 'C' ? 6 : upper == 'H' || upper == 'V' ? 1 : 2;
            for (int k = 0; k < count; k++) {
                while (d.charAt(i) == ' ' || d.charAt(i) == ',') i++;
                int j = i;
                if (d.charAt(j) == '-' || d.charAt(j) == '+') j++;
                while (j < d.length() && Character.isDigit(d.charAt(j))) j++;
                if (j < d.length() && d.charAt(j) == '.') {
                    j++;
                    while (j < d.length() && Character.isDigit(d.charAt(j))) j++;
                }
                n[k] = Float.parseFloat(d.substring(i, j));
                i = j;
            }
            boolean relative = Character.isLowerCase(command);
            switch (upper) {
                case 'M':
                    x = relative ? x + n[0] : n[0];
                    y = relative ? y + n[1] : n[1];
                    p.moveTo(x, y);
                    startX = x;
                    startY = y;
                    command = relative ? 'l' : 'L';
                    break;
                case 'L':
                    x = relative ? x + n[0] : n[0];
                    y = relative ? y + n[1] : n[1];
                    p.lineTo(x, y);
                    break;
                case 'H':
                    x = relative ? x + n[0] : n[0];
                    p.lineTo(x, y);
                    break;
                case 'V':
                    y = relative ? y + n[0] : n[0];
                    p.lineTo(x, y);
                    break;
                default: // C
                    float ox = relative ? x : 0, oy = relative ? y : 0;
                    p.cubicTo(ox + n[0], oy + n[1], ox + n[2], oy + n[3], ox + n[4], oy + n[5]);
                    x = ox + n[4];
                    y = oy + n[5];
            }
        }
        return p;
    }
}
