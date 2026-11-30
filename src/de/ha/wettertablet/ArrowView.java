package de.ha.wettertablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Windpfeil; zeigt in die Richtung, in die der Wind weht (Herkunft + 180°). */
public class ArrowView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float degrees = Float.NaN;

    public ArrowView(Context c) {
        super(c);
        paint.setColor(0xFF8AB4F8);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setColor(int color) {
        if (paint.getColor() == color) return;
        paint.setColor(color);
        invalidate();
    }

    /** @param fromDegrees meteorologische Windrichtung (woher), NaN = unbekannt */
    public void setDirection(float fromDegrees) {
        degrees = Float.isNaN(fromDegrees) ? Float.NaN : (fromDegrees + 180f) % 360f;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (Float.isNaN(degrees)) return;
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h) / 2f * 0.9f;
        c.save();
        c.translate(w / 2f, h / 2f);
        c.rotate(degrees);
        path.reset();
        path.moveTo(0, -s);
        path.lineTo(s * 0.62f, s);
        path.lineTo(0, s * 0.55f);
        path.lineTo(-s * 0.62f, s);
        path.close();
        c.drawPath(path, paint);
        c.restore();
    }
}
