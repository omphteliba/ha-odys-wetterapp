package de.ha.wettertablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Mond als Scheibe: beleuchteter Teil hell, Rest dunkel (Ansicht von der Nordhalbkugel). */
public class MoonView extends View {
    private final Paint dark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF disc = new RectF(), term = new RectF();
    /** 0 = Neumond, 0.5 = Vollmond. */
    private double phase = Double.NaN;

    public MoonView(Context c) {
        super(c);
        dark.setColor(0xFF3A3F4A);
        lit.setColor(0xFFF1EBD0);
        ring.setColor(0xFF3A3F4A);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * c.getResources().getDisplayMetrics().density);
    }

    public void setColors(int shadow, int light) {
        dark.setColor(shadow);
        lit.setColor(light);
        ring.setColor(shadow);
        invalidate();
    }

    public void setPhase(double p) {
        if (p == phase) return;
        phase = p;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (Double.isNaN(phase)) return;
        float r = Math.min(getWidth(), getHeight()) / 2f - 2;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        disc.set(cx - r, cy - r, cx + r, cy + r);
        c.drawOval(disc, dark);
        drawPhase(c, cx, cy, r);
        // Rand in Schattenfarbe, damit auch der volle Mond sich vom Hintergrund abhebt
        c.drawOval(disc, ring);
    }

    private void drawPhase(Canvas c, float cx, float cy, float r) {
        double k = Math.cos(2 * Math.PI * phase);   // 1 = neu, -1 = voll
        float w = (float) (r * Math.abs(k));
        term.set(cx - w, cy - r, cx + w, cy + r);
        boolean zunehmend = phase < 0.5;
        boolean sichel = k > 0;

        path.reset();
        path.moveTo(cx, cy - r);
        // beleuchteter Rand: zunehmend rechts, abnehmend links
        path.arcTo(disc, -90, zunehmend ? 180 : -180);
        // Schattengrenze (Halbellipse) zurück nach oben
        boolean rechts = zunehmend == sichel;
        path.arcTo(term, 90, rechts ? -180 : 180);
        path.close();
        c.drawPath(path, lit);
    }
}
