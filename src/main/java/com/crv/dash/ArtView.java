package com.crv.dash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Cover art as a rounded square, cropped from the middle. An empty dark square stands in when there is none. */
final class ArtView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds = new RectF();
    private final float size;
    private Bitmap shown;
    private BitmapShader shader;

    ArtView(Context context, float sizeDp) {
        super(context);
        size = sizeDp * context.getResources().getDisplayMetrics().density;
    }

    void setArtwork(Bitmap artwork) {
        if (artwork == shown) return;
        shown = artwork;
        shader = null;
        if (artwork != null && !artwork.isRecycled()) {
            int side = Math.min(artwork.getWidth(), artwork.getHeight());
            float left = (artwork.getWidth() - side) / 2f, top = (artwork.getHeight() - side) / 2f;
            shader = new BitmapShader(artwork, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix matrix = new Matrix();
            matrix.setRectToRect(new RectF(left, top, left + side, top + side), new RectF(0, 0, size, size),
                    Matrix.ScaleToFit.FILL);
            shader.setLocalMatrix(matrix);
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(Math.round(size), Math.round(size));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        bounds.set(0, 0, size, size);
        paint.setShader(shader);
        paint.setColor(ClusterView.EMPTY_ART);
        canvas.drawRoundRect(bounds, size * 0.11f, size * 0.11f, paint);
    }
}
