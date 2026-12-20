package com.crv.dash;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;

/** Gives the live Spotify Jam row a tap target and displays its code over CarPlay. */
final class JamOverlay {
    private static final String TAG = "CrvJam";
    // Allow Spotify's transition and a fresh frame on the head unit after a rapid tap.
    private static final long TAP_WINDOW_MS = 1500;
    private final Context context;
    private final WindowManager windows;
    private final Runnable captureAfterTap;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TouchReader touches = new TouchReader(null, this::onTouch);
    private boolean enabled;
    private View target;
    private JamParser.Code code;
    private long dismissedAt;
    private volatile ZoomView zoom;
    private volatile int revision;
    private volatile Tap pending;

    static final class Tap {
        final int x, y;
        final long expiresAt;

        Tap(int x, int y, long expiresAt) {
            this.x = x;
            this.y = y;
            this.expiresAt = expiresAt;
        }
    }

    JamOverlay(Context context, Runnable captureAfterTap) {
        this.context = context;
        this.captureAfterTap = captureAfterTap;
        windows = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    void setEnabled(boolean enabled) {
        if (this.enabled == enabled) return;
        this.enabled = enabled;
        if (enabled) touches.start();
        else {
            touches.stop();
            clear();
        }
    }

    boolean isExpanded() {
        return zoom != null;
    }

    int revision() {
        return revision;
    }

    private void onTouch(int x, int y, long downAt) {
        boolean inRow = JamParser.inEitherRow(x, y);
        if (!inRow && pending == null) return;
        Tap tap = new Tap(x, y, SystemClock.uptimeMillis() + TAP_WINDOW_MS);
        main.post(() -> {
            if (!enabled || zoom != null || downAt <= dismissedAt) return;
            if (!inRow || !NavReader.carPlayInFront(context)) {
                pending = null;
                return;
            }
            // The QR row can accept a touch before the next periodic capture has installed its window.
            pending = tap;
            captureAfterTap.run();
        });
    }

    Tap pendingTap() {
        Tap tap = pending;
        return tap != null && SystemClock.uptimeMillis() < tap.expiresAt ? tap : null;
    }

    // Called by the capture thread with the tap that was pending when this frame was taken.
    void publish(int frameRevision, JamParser.Code latest, Tap tap) {
        main.post(() -> {
            if (!enabled || revision != frameRevision || zoom != null) return;
            updateTarget(latest);
            if (latest != null && tap != null && tap == pendingTap() && latest.contains(tap.x, tap.y)) {
                Log.d(TAG, "Confirmed a tap during the Jam screen transition");
                expand();
            }
        });
    }

    void leaveCarPlay() {
        main.post(() -> {
            if ((target != null || zoom != null || pending != null) && !NavReader.carPlayInFront(context)) clear();
        });
    }

    private void updateTarget(JamParser.Code latest) {
        if (latest == null || (code != null && code.rowOffset != latest.rowOffset)) removeTarget();
        code = latest;
        if (latest == null || target != null) return;

        View row = new View(context);
        row.setContentDescription("Enlarge Spotify Jam QR code");
        row.setOnClickListener(v -> expand());
        WindowManager.LayoutParams params = params(JamParser.ROW_RIGHT - JamParser.ROW_LEFT,
                JamParser.ROW_BOTTOM - JamParser.ROW_TOP);
        params.x = JamParser.ROW_LEFT + latest.rowOffset;
        params.y = JamParser.ROW_TOP;
        if (add(row, params)) target = row;
    }

    private void expand() {
        if (code == null || zoom != null) return;
        if (!NavReader.carPlayInFront(context)) {
            clear();
            return;
        }
        ZoomView enlarged = new ZoomView(context, code);
        enlarged.setOnClickListener(v -> dismiss());
        if (add(enlarged, params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))) {
            pending = null;
            revision++;
            zoom = enlarged;
            removeTarget();
        }
    }

    private void dismiss() {
        ZoomView enlarged = zoom;
        if (enlarged != null) enlarged.close(() -> removeZoom(enlarged));
    }

    private void removeZoom(ZoomView enlarged) {
        if (zoom != enlarged) return;
        // A dismissal can land over the small QR row behind the expanded code, even during the exit.
        dismissedAt = SystemClock.uptimeMillis();
        enlarged.stopAnimation();
        remove(enlarged);
        revision++;
        zoom = null;
    }

    private void clear() {
        pending = null;
        revision++;
        if (zoom != null) removeZoom(zoom);
        removeTarget();
    }

    private void removeTarget() {
        code = null;
        if (target == null) return;
        remove(target);
        target = null;
    }

    private boolean add(View view, WindowManager.LayoutParams params) {
        try {
            windows.addView(view, params);
            return true;
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not open the Jam QR window", error);
            return false;
        }
    }

    private void remove(View view) {
        try {
            windows.removeViewImmediate(view);
        } catch (IllegalArgumentException alreadyGone) {
            Log.w(TAG, "The Jam QR window was already gone", alreadyGone);
        }
    }

    private static WindowManager.LayoutParams params(int width, int height) {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.setTitle("Dashi Spotify Jam");
        return params;
    }

    private static final class ZoomView extends View {
        private static final int QUIET_ZONE = 4; // modules of white space needed around the code
        private static final int FRAME_PADDING = 7; // keeps the quiet zone clear of the rounded corners
        private static final float CORNER_RADIUS = 22f;
        private static final int CAPTION_GAP = 10;
        private static final String CAPTION = "Scan the code to join the Jam";
        private static final long OPEN_MS = 280, CLOSE_MS = 220;
        private final JamParser.Code code;
        private final RectF frame = new RectF();
        private final Paint cardPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Paint captionPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private Bitmap card;
        private ValueAnimator animation;
        private float progress, startScale;
        private float captionBaseline;
        private boolean outsideDown, closing;

        ZoomView(Context context, JamParser.Code code) {
            super(context);
            this.code = code;
            captionPaint.setColor(Color.WHITE);
            captionPaint.setTypeface(ClusterView.typeface(context));
            captionPaint.setTextAlign(Paint.Align.CENTER);
            captionPaint.setTextSize(20f);
            setContentDescription("Spotify Jam QR code. " + CAPTION);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            animateTo(1f, OPEN_MS, null);
        }

        void close(Runnable finish) {
            if (closing) return;
            closing = true;
            animateTo(0f, CLOSE_MS, finish);
        }

        void stopAnimation() {
            if (animation == null) return;
            animation.removeAllListeners();
            animation.cancel();
            animation = null;
        }

        private void animateTo(float end, long duration, Runnable finish) {
            stopAnimation();
            animation = ValueAnimator.ofFloat(progress, end);
            animation.setDuration(duration);
            animation.setInterpolator(closing ? new AccelerateDecelerateInterpolator()
                    : new DecelerateInterpolator(1.5f));
            animation.addUpdateListener(animator -> {
                progress = (float) animator.getAnimatedValue();
                invalidate();
            });
            animation.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animator) {
                    animation = null;
                    if (finish != null) finish.run();
                }
            });
            animation.start();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            int modules = code.size + 2 * QUIET_ZONE;
            int captionHeight = (int) Math.ceil(captionPaint.descent() - captionPaint.ascent());
            int captionSpace = CAPTION_GAP + captionHeight;
            int available = Math.min(width, height - captionSpace) - 32 - 2 * FRAME_PADDING;
            int module = Math.max(1, available / modules);
            int size = module * modules + 2 * FRAME_PADDING;
            int left = (width - size) / 2;
            int top = (height - size - captionSpace) / 2;
            frame.set(left, top, left + size, top + size);
            captionBaseline = frame.bottom + CAPTION_GAP - captionPaint.ascent();
            startScale = (float) JamParser.CODE_SIZE / size;
            card = renderCard(size, module);
        }

        private Bitmap renderCard(int size, int module) {
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(new RectF(0, 0, size, size), CORNER_RADIUS, CORNER_RADIUS, paint);
            paint.setAntiAlias(false);
            paint.setColor(Color.BLACK);
            int inset = FRAME_PADDING + QUIET_ZONE * module;
            for (int y = 0; y < code.size; y++) {
                for (int x = 0; x < code.size; x++) {
                    if (!code.dark[y * code.size + x]) continue;
                    int xPixel = inset + x * module;
                    int yPixel = inset + y * module;
                    canvas.drawRect(xPixel, yPixel, xPixel + module, yPixel + module, paint);
                }
            }
            return bitmap;
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawColor(Math.round(0xbf * progress) << 24, PorterDuff.Mode.SRC);
            if (card == null || progress == 0f) return;
            canvas.save();
            canvas.translate(centerX() - frame.centerX(), centerY() - frame.centerY());
            canvas.scale(scale(), scale(), frame.centerX(), frame.centerY());
            cardPaint.setAlpha(Math.round(255 * progress));
            canvas.drawBitmap(card, null, frame, cardPaint);
            captionPaint.setAlpha(Math.round(255 * Math.max(0f, (progress - 0.35f) / 0.65f)));
            canvas.drawText(CAPTION, frame.centerX(), captionBaseline, captionPaint);
            canvas.restore();
        }

        private float scale() {
            return startScale + (1f - startScale) * progress;
        }

        private float centerX() {
            return code.sourceCenterX() + (frame.centerX() - code.sourceCenterX()) * progress;
        }

        private float centerY() {
            return code.sourceCenterY() + (frame.centerY() - code.sourceCenterY()) * progress;
        }

        private boolean insideFrame(float x, float y) {
            if (card == null || progress == 0f) return false;
            x = frame.centerX() + (x - centerX()) / scale();
            y = frame.centerY() + (y - centerY()) / scale();
            if (!frame.contains(x, y)) return false;
            float dx = Math.max(0, Math.abs(x - frame.centerX()) - frame.width() / 2 + CORNER_RADIUS);
            float dy = Math.max(0, Math.abs(y - frame.centerY()) - frame.height() / 2 + CORNER_RADIUS);
            return dx * dx + dy * dy <= CORNER_RADIUS * CORNER_RADIUS;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (closing) return true;
            boolean outside = !insideFrame(event.getX(), event.getY());
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) outsideDown = outside;
            if (event.getActionMasked() == MotionEvent.ACTION_UP && outsideDown && outside) performClick();
            return true;
        }
    }
}
