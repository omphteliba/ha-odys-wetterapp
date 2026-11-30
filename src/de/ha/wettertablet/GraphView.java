package de.ha.wettertablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Einfacher Linienverlauf (z. B. Temperatur der letzten 24 h). */
public class GraphView extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.GERMANY);

    private long[] times = new long[0];
    private double[] values = new double[0];
    private long spanMs = 24L * 3600 * 1000;
    private String title = "";
    private String unit = "";

    public GraphView(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(3 * d);
        line.setColor(0xFFFDD663);
        line.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        grid.setColor(0x33FFFFFF);
        grid.setStrokeWidth(1 * d);
        text.setColor(0xFF9AA0A6);
        text.setTextSize(15 * c.getResources().getDisplayMetrics().scaledDensity);
    }

    public void setup(String title, String unit, int color, long spanMs) {
        this.title = title;
        this.unit = unit;
        this.spanMs = spanMs;
        line.setColor(color);
        invalidate();
    }

    public void setData(long[] t, double[] v) {
        times = t;
        values = v;
        invalidate();
    }

    private static String fmt(double v) {
        return String.format(Locale.GERMANY, "%.1f", v);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float d = getResources().getDisplayMetrics().density;
        float padL = 14 * d, padR = 14 * d, padT = 34 * d, padB = 26 * d;
        float tx = text.getTextSize();
        c.drawText(title, padL, 10 * d + tx, text);

        long now = System.currentTimeMillis();
        long start = now - spanMs;
        float gw = w - padL - padR, gh = h - padT - padB;

        // Stundenmarken alle 6 h
        text.setTextAlign(Paint.Align.CENTER);
        long step = 6L * 3600 * 1000;
        long first = ((start / step) + 1) * step;
        for (long t = first; t < now; t += step) {
            float x = padL + gw * (t - start) / (float) spanMs;
            c.drawLine(x, padT, x, padT + gh, grid);
            c.drawText(hm.format(new Date(t)), x, h - 6 * d, text);
        }
        text.setTextAlign(Paint.Align.LEFT);

        int n = values.length;
        if (n < 2) {
            c.drawText("Noch keine Daten", padL, padT + gh / 2, text);
            return;
        }
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        for (double v : values) {
            if (v < min) min = v;
            if (v > max) max = v;
        }
        double lo = min, hi = max;
        if (hi - lo < 2) {
            double m = (hi + lo) / 2;
            lo = m - 1;
            hi = m + 1;
        }
        double range = hi - lo;

        // Nulllinie, falls im Bereich
        if (lo < 0 && hi > 0) {
            float y0 = (float) (padT + gh * (hi - 0) / range);
            Paint z = new Paint(grid);
            z.setColor(0x668AB4F8);
            c.drawLine(padL, y0, padL + gw, y0, z);
        }

        path.reset();
        float lastX = padL, firstX = padL;
        for (int i = 0; i < n; i++) {
            long t = Math.max(times[i], start);
            float x = padL + gw * (t - start) / (float) spanMs;
            float y = (float) (padT + gh * (hi - values[i]) / range);
            if (i == 0) {
                path.moveTo(x, y);
                firstX = x;
            } else {
                path.lineTo(x, y);
            }
            lastX = x;
        }
        // bis "jetzt" mit letztem Wert fortsetzen
        float yLast = (float) (padT + gh * (hi - values[n - 1]) / range);
        path.lineTo(padL + gw, yLast);
        lastX = padL + gw;

        Path area = new Path(path);
        area.lineTo(lastX, padT + gh);
        area.lineTo(firstX, padT + gh);
        area.close();
        int col = line.getColor();
        fill.setShader(new LinearGradient(0, padT, 0, padT + gh,
                (col & 0x00FFFFFF) | 0x55000000, (col & 0x00FFFFFF), Shader.TileMode.CLAMP));
        c.drawPath(area, fill);
        c.drawPath(path, line);

        // Min/Max rechts oben
        String mm = "min " + fmt(min) + unit + "   max " + fmt(max) + unit;
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText(mm, w - padR, 10 * d + tx, text);
        text.setTextAlign(Paint.Align.LEFT);
    }
}
