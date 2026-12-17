package com.offlinegnss.navigator.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

import org.maplibre.android.annotations.Icon;
import org.maplibre.android.annotations.IconFactory;

/**
 * Numbered map pins for route stops. The pin tip is the bottom centre of the bitmap, which is where
 * MapLibre anchors a marker, so the tip sits exactly on the coordinate. The last stop (the destination)
 * is larger and orange so it stands out from the teal intermediate stops.
 */
public final class StopIcons {
    private static final int STOP_COLOR = Color.parseColor("#0F766E");
    private static final int DESTINATION_COLOR = Color.parseColor("#D9480F");

    private StopIcons() {}

    public static Icon create(Context ctx, int number, boolean destination) {
        float d = ctx.getResources().getDisplayMetrics().density;
        float w = (destination ? 28 : 22) * d;
        float h = (destination ? 37 : 29) * d;
        Bitmap bmp = Bitmap.createBitmap((int) Math.ceil(w), (int) Math.ceil(h), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = w / 2f;
        float inset = 1.5f * d;

        // White outline first, then the coloured pin slightly smaller, so it reads on satellite and street maps.
        drawPin(canvas, paint, r, r, h, Color.WHITE);
        drawPin(canvas, paint, r, r - inset, h - inset, destination ? DESTINATION_COLOR : STOP_COLOR);

        paint.setColor(Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
        String text = number > 99 ? "99+" : String.valueOf(number);
        paint.setTextSize((destination ? 13 : 11) * d * (text.length() > 2 ? 0.75f : 1f));
        float baseline = r - (paint.ascent() + paint.descent()) / 2f;
        canvas.drawText(text, r, baseline, paint);

        return IconFactory.getInstance(ctx).fromBitmap(bmp);
    }

    /** Circle centred at (cx, cx) with radius rr, plus a triangle that ends in the tip at (cx, tipY). */
    private static void drawPin(Canvas canvas, Paint paint, float cx, float rr, float tipY, int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cx, rr, paint);
        Path tip = new Path();
        tip.moveTo(cx - rr * 0.75f, cx + rr * 0.5f);
        tip.lineTo(cx, tipY);
        tip.lineTo(cx + rr * 0.75f, cx + rr * 0.5f);
        tip.close();
        canvas.drawPath(tip, paint);
    }
}
