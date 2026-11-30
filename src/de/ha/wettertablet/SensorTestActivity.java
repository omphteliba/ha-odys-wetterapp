package de.ha.wettertablet;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sensortest (Einstellungen → „Sensoren testen“): zeigt für jeden gemeldeten Sensor live,
 * ob er überhaupt Werte liefert. Viele Billig-Tablets melden Sensoren, die gar nicht verbaut sind.
 * Werte gehen zusätzlich ins Log (Tag "SensorTest"), lesbar per: adb logcat -s SensorTest
 */
public class SensorTestActivity extends Activity implements SensorEventListener {
    private static final String TAG = "SensorTest";

    private SensorManager sm;
    private final Map<Sensor, TextView> rows = new HashMap<>();
    private final Map<Sensor, Integer> counts = new HashMap<>();
    private final Map<Sensor, Long> lastLog = new HashMap<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(16 * d);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(pad, pad, pad, pad);

        TextView h = new TextView(this);
        h.setText("Sensortest – Hand vors Tablet halten, Licht an/aus, Tablet bewegen");
        h.setTextSize(18);
        h.setPadding(0, 0, 0, pad / 2);
        l.addView(h);

        sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        List<Sensor> all = sm.getSensorList(Sensor.TYPE_ALL);
        for (Sensor s : all) {
            TextView t = new TextView(this);
            t.setTextSize(16);
            t.setPadding(0, pad / 3, 0, pad / 3);
            t.setText(s.getName() + " (Typ " + s.getType() + ")\n   noch kein Wert");
            l.addView(t);
            rows.put(s, t);
            counts.put(s, 0);
        }
        Log.i(TAG, "gemeldete Sensoren: " + all.size());

        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        for (Sensor s : rows.keySet()) {
            boolean ok = sm.registerListener(this, s, SensorManager.SENSOR_DELAY_UI);
            if (!ok) {
                rows.get(s).setText(s.getName() + " (Typ " + s.getType() + ")\n   lässt sich nicht aktivieren");
                Log.i(TAG, s.getName() + ": registerListener fehlgeschlagen");
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        sm.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        int n = counts.get(e.sensor) + 1;
        counts.put(e.sensor, n);
        StringBuilder v = new StringBuilder();
        for (int i = 0; i < Math.min(3, e.values.length); i++) {
            if (i > 0) v.append(" / ");
            v.append(String.format(Locale.GERMANY, "%.2f", e.values[i]));
        }
        TextView t = rows.get(e.sensor);
        if (t != null) {
            t.setText(e.sensor.getName() + " (Typ " + e.sensor.getType() + ")\n   " + v + "   · " + n + " Messungen");
        }
        long now = SystemClock.elapsedRealtime();
        Long last = lastLog.get(e.sensor);
        if (last == null || now - last > 1000) {
            lastLog.put(e.sensor, now);
            Log.i(TAG, e.sensor.getName() + " | " + v + " | n=" + n);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
