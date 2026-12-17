package com.crv.dash;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

/** Positions real buttons over the artwork and handles paging within Dashi's own window. */
final class LauncherWorkspace extends ViewGroup implements LauncherHeaderStatus.Listener {
    interface Listener {
        void open(int control);
    }

    static final int INSTRUMENTS = HomeLayout.CONTROLS;
    static final int MENU = INSTRUMENTS + 1, SOURCE = INSTRUMENTS + 2;
    private static final String[] TILES = {"Audio", "Phone", "Info", "Settings", "HondaLink", "Smartphone Connection"};
    private final HomeView artwork;
    private final LauncherHeaderView header;
    private final BubbleView bubbles;
    private final Listener listener;
    private final int firstButton, firstPageButton;
    private Button projection;
    private int projectionType = LauncherPlatform.UNKNOWN;
    private int page = HomeLayout.LAST_PAGE;
    private float downX, downY;
    private boolean tracking;
    private int swipeDirection;

    LauncherWorkspace(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        Typeface face = ClusterView.typeface(context);
        artwork = new HomeView(context, face);
        artwork.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(artwork);
        header = new LauncherHeaderView(context, face);
        addView(header);
        bubbles = new BubbleView(context, face);
        addView(bubbles);
        firstButton = getChildCount();
        addHeaderButton("Menu", LauncherHeaderView.MENU_X, MENU);
        addHeaderButton("Source", LauncherHeaderView.SOURCE_X, SOURCE);
        firstPageButton = getChildCount();
        addButtons();
    }

    int page() {
        return page;
    }

    void setPage(int next) {
        if (next < 0 || next >= HomeLayout.PAGES || next == page) return;
        page = next;
        artwork.setPage(page);
        removeViews(firstPageButton, getChildCount() - firstPageButton);
        addButtons();
    }

    void setSong(SongReader.Song song) {
        if (song == null) artwork.setSong(null, null, null);
        else artwork.setSong(song.title, song.artist, song.artwork);
    }

    void setProjection(int type) {
        projectionType = type;
        artwork.setProjection(type);
        if (projection != null) {
            projection.setContentDescription(LauncherPlatform.projectionLabel(type));
        }
    }

    @Override public void updateHeader(LauncherHeaderStatus status) {
        header.update(status);
    }

    @Override public void showFan(int level) {
        bubbles.showFan(level);
    }

    void clearBubbles() {
        bubbles.clear();
    }

    private void addHeaderButton(String title, int left, int control) {
        Rect bounds = new Rect(left, LauncherHeaderView.ACTION_TOP, left + LauncherHeaderView.ACTION_WIDTH,
                LauncherHeaderView.ACTION_BOTTOM);
        addButton(title, bounds, () -> listener.open(control));
    }

    private void addButtons() {
        projection = null;
        if (page == HomeLayout.LAST_PAGE) {
            for (int tile = 0; tile < TILES.length; tile++) {
                Button button = addTile(TILES[tile], tile, tile);
                if (tile == HomeLayout.CARPLAY) projection = button;
            }
            setProjection(projectionType);
            addRound("Dashi settings", HomeLayout.DASHI_X, HomeLayout.DASHI);
            addRound("Apps", HomeLayout.APPS_X, HomeLayout.APPS);
        } else if (page == HomeLayout.LAST_PAGE - 1) {
            addTile("Instrument Panel", HomeLayout.AUDIO, INSTRUMENTS);
        }
        if (page > 0) addButton("Previous page", new Rect(0, 226, 51, 298), () -> setPage(page - 1));
        if (page < HomeLayout.LAST_PAGE) {
            addButton("Next page", new Rect(750, 226, 800, 298), () -> setPage(page + 1));
        }
        for (int index = 0; index < HomeLayout.PAGES; index++) {
            int selected = index;
            int x = HomeLayout.dotX(index);
            Button dot = addButton("Page " + (index + 1), new Rect(x - 15, 440, x + 15, 480),
                    () -> setPage(selected));
            dot.setSelected(index == page);
        }
    }

    private Button addTile(String name, int tile, int control) {
        int x = HomeLayout.tileLeft(tile), y = HomeLayout.tileTop(tile);
        return addButton(name, new Rect(x, y, x + HomeLayout.TILE_WIDTH, y + HomeLayout.TILE_HEIGHT),
                () -> open(control, tile));
    }

    private void addRound(String name, int x, int control) {
        int y = HomeLayout.ROUND_Y;
        addButton(name, new Rect(x - 30, y - 30, x + 30, y + 30), () -> open(control, control));
    }

    private void open(int control, int artworkControl) {
        artwork.press(artworkControl);
        listener.open(control);
    }

    private Button addButton(String name, Rect bounds, Runnable click) {
        Button button = new Button(getContext());
        button.setContentDescription(name);
        button.setBackgroundColor(Color.TRANSPARENT);
        button.setTag(bounds);
        button.setOnClickListener(view -> click.run());
        addView(button);
        return button;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(width, height);
        artwork.measure(exact(width), exact(height));
        header.measure(exact(width), exact(y(LauncherHeaderView.HEIGHT, height)));
        bubbles.measure(exact(width), exact(Math.min(height, BubbleView.STRIP_HEIGHT)));
        for (int index = firstButton; index < getChildCount(); index++) {
            View child = getChildAt(index);
            Rect bounds = (Rect) child.getTag();
            child.measure(exact(x(bounds.right, width) - x(bounds.left, width)),
                    exact(y(bounds.bottom, height) - y(bounds.top, height)));
        }
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left, height = bottom - top;
        artwork.layout(0, 0, width, height);
        header.layout(0, 0, width, y(LauncherHeaderView.HEIGHT, height));
        bubbles.layout(0, height - bubbles.getMeasuredHeight(), width, height);
        for (int index = firstButton; index < getChildCount(); index++) {
            View child = getChildAt(index);
            Rect bounds = (Rect) child.getTag();
            child.layout(x(bounds.left, width), y(bounds.top, height), x(bounds.right, width), y(bounds.bottom, height));
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                tracking = event.getY() >= header.getBottom();
                swipeDirection = 0;
                downX = event.getX();
                downY = event.getY();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (tracking) recordSwipe(event);
                break;
            case MotionEvent.ACTION_UP:
                if (tracking) recordSwipe(event);
                boolean swipe = tracking && swipeDirection != 0;
                tracking = false;
                if (swipe) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    setPage(page + swipeDirection);
                    return true;
                }
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(event);
    }

    private void recordSwipe(MotionEvent event) {
        float dx = event.getX() - downX, dy = event.getY() - downY;
        if (Math.abs(dx) >= getWidth() / 10f && Math.abs(dx) > Math.abs(dy)) {
            swipeDirection = dx < 0 ? 1 : -1;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        return true;
    }

    private static int exact(int dimension) {
        return MeasureSpec.makeMeasureSpec(dimension, MeasureSpec.EXACTLY);
    }

    private static int x(int coordinate, int width) {
        return coordinate * width / HomeView.WIDTH;
    }

    private static int y(int coordinate, int height) {
        return coordinate * height / HomeView.HEIGHT;
    }
}
