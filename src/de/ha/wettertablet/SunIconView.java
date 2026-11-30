package de.ha.wettertablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Symbol für Sonnenauf- bzw. -untergang: halbe Sonne über dem Horizont mit Strahlen
 * und einem kleinen Pfeil nach oben (Aufgang) oder unten (Untergang).
 */
public class SunIconView extends View {
    private final Paint sun = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();
    private final boolean rising;

    public SunIconView(Context c, boolean rising, int color) {
        super(c);
        this.rising = rising;
        sun.setColor(color);
        sun.setStyle(Paint.Style.FILL);
        line.setColor(color);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        arrow.setColor(color);
        arrow.setStyle(Paint.Style.FILL);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f;
        float horizon = h * 0.72f;
        float r = s * 0.22f;
        line.setStrokeWidth(Math.max(2f, s * 0.06f));

        // halbe Sonnenscheibe über dem Horizont
        oval.set(cx - r, horizon - r, cx + r, horizon + r);
        c.drawArc(oval, 180, 180, true, sun);

        // Strahlen
        for (int a = 180; a <= 360; a += 45) {
            double rad = Math.toRadians(a);
            float x1 = cx + (float) Math.cos(rad) * r * 1.45f;
            float y1 = horizon + (float) Math.sin(rad) * r * 1.45f;
            float x2 = cx + (float) Math.cos(rad) * r * 1.95f;
            float y2 = horizon + (float) Math.sin(rad) * r * 1.95f;
            c.drawLine(x1, y1, x2, y2, line);
        }

        // Horizont
        c.drawLine(w * 0.08f, horizon, w * 0.92f, horizon, line);

        // Pfeil unter dem Horizont: nach oben = Aufgang, nach unten = Untergang
        float aw = s * 0.13f, top = horizon + s * 0.07f, bot = h * 0.98f;
        path.reset();
        if (rising) {
            path.moveTo(cx, top);
            path.lineTo(cx + aw, bot);
            path.lineTo(cx - aw, bot);
        } else {
            path.moveTo(cx, bot);
            path.lineTo(cx + aw, top);
            path.lineTo(cx - aw, top);
        }
        path.close();
        c.drawPath(path, arrow);
    }
}
