package com.offlinegnss.navigator.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/**
 * Marketplace-style radius overlay: dims everything outside a circle and draws the circle outline.
 * It never consumes touches, so the map underneath stays pannable and zoomable.
 */
public class AreaCircleView extends View {
    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path scrimPath = new Path();
    private float cx, cy, radiusPx;
    private boolean hasCircle = false;

    public AreaCircleView(Context context) { super(context); init(); }

    public AreaCircleView(Context context, AttributeSet attrs) { super(context, attrs); init(); }

    public AreaCircleView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        float d = getResources().getDisplayMetrics().density;
        scrimPaint.setStyle(Paint.Style.FILL);
        scrimPaint.setColor(0x66000000);
        outlinePaint.setStyle(Paint.Style.STROKE);
        outlinePaint.setStrokeWidth(5f * d);
        outlinePaint.setColor(0xFFFFFFFF);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(2.5f * d);
        ringPaint.setColor(0xFF0F766E);
        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(0xFF0F766E);
        setWillNotDraw(false);
    }

    /** Position and size are in this view's pixels. A radius under 1 px hides the circle. */
    public void setCircle(float centerX, float centerY, float radius) {
        cx = centerX;
        cy = centerY;
        radiusPx = radius;
        hasCircle = radius >= 1f;
        invalidate();
    }

    public void clear() {
        hasCircle = false;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!hasCircle) return;
        float d = getResources().getDisplayMetrics().density;
        scrimPath.reset();
        scrimPath.setFillType(Path.FillType.EVEN_ODD);
        scrimPath.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
        scrimPath.addCircle(cx, cy, radiusPx, Path.Direction.CW);
        canvas.drawPath(scrimPath, scrimPaint);
        canvas.drawCircle(cx, cy, radiusPx, outlinePaint);
        canvas.drawCircle(cx, cy, radiusPx, ringPaint);
        canvas.drawCircle(cx, cy, 6f * d, outlinePaint);
        canvas.drawCircle(cx, cy, 5f * d, dotPaint);
    }
}
