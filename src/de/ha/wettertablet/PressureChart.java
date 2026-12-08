package de.ha.wettertablet;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Hintergrund der Luftdruck-Kachel: Kachelfläche plus dezente Verlaufskurve der letzten
 * 24 Stunden (rechts = jetzt). Die Kurve liegt unter der Schrift und ist bewusst blass.
 */
final class PressureChart extends Drawable {
    static final long WINDOW_MS = 24 * 3600_000L;
    /** Mindest-Spanne der y-Achse, damit kleine Schwankungen nicht dramatisch aussehen. */
    private static final float MIN_SPAN = 10f;

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curve = new Path(), area = new Path(), clip = new Path();
    private final RectF box = new RectF();
    private final float radius;
    private long[] t = new long[0];
    private float[] v = new float[0];

    PressureChart(float radius, float stroke) {
        this.radius = radius;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(stroke);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    void setColors(int tile, int fillColor, int lineColor) {
        bg.setColor(tile);
        fill.setColor(fillColor);
        line.setColor(lineColor);
        invalidateSelf();
    }

    void setData(long[] times, float[] values) {
        t = times;
        v = values;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        box.set(b);
        c.drawRoundRect(box, radius, radius, bg);
        if (v.length < 2) return;

        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (float x : v) {
            lo = Math.min(lo, x);
            hi = Math.max(hi, x);
        }
        float mid = (lo + hi) / 2, span = Math.max(MIN_SPAN, hi - lo);
        lo = mid - span / 2;

        // Kurve im Band zwischen 35 % und 92 % der Kachelhöhe
        float top = b.top + b.height() * 0.35f, bottom = b.top + b.height() * 0.92f;
        long end = System.currentTimeMillis(), start = end - WINDOW_MS;
        curve.reset();
        boolean first = true;
        float x0 = 0, xn = 0;
        for (int i = 0; i < v.length; i++) {
            float x = b.left + (t[i] - start) / (float) WINDOW_MS * b.width();
            float y = bottom - (v[i] - lo) / span * (bottom - top);
            if (first) {
                curve.moveTo(x, y);
                x0 = x;
                first = false;
            } else {
                curve.lineTo(x, y);
            }
            xn = x;
        }
        // letzten Wert bis zum rechten Rand (= jetzt) fortführen
        if (xn < b.right) {
            curve.rLineTo(b.right - xn, 0);
            xn = b.right;
        }
        area.set(curve);
        area.lineTo(xn, b.bottom);
        area.lineTo(x0, b.bottom);
        area.close();

        clip.reset();
        clip.addRoundRect(box, radius, radius, Path.Direction.CW);
        int save = c.save();
        c.clipPath(clip);
        c.drawPath(area, fill);
        c.drawPath(curve, line);
        c.restoreToCount(save);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
