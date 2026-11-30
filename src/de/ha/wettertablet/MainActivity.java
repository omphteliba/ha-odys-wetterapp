package de.ha.wettertablet;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Vollbild-Anzeige der Wetterstation (Ecowitt WS90 / SBWS-90CM 6E88) aus Home Assistant.
 * Holt die Werte per REST-API (/api/states/<entity>) alle 30 s.
 * Langer Druck auf die Uhr öffnet die Einstellungen.
 */
public class MainActivity extends Activity implements SensorEventListener {
    private static final String P = "sensor.garagendach_sbws_90cm_6e88_";
    static final String TEMP = P + "temperatur";
    static final String DEW = P + "taupunkt";
    static final String CHILL = "sensor.draussen_wind_chill";
    static final String WIND = P + "geschwindigkeit";
    static final String GUST = P + "geschwindigkeit_2";
    static final String DIR = P + "richtung";
    static final String DIR_TXT = "sensor.windrichtung_garagendach";
    static final String BFT = "sensor.windstarke_garagendach";
    static final String HUM = P + "luftfeuchtigkeit";
    static final String ABS_HUM = "sensor.draussen_absolute_luftfeuchtigkeit";
    static final String RAIN_DAY = P + "regen_heute";
    static final String RAIN_MONTH = P + "regen_monat";
    static final String WET = "binary_sensor.garagendach_sbws_90cm_6e88_feuchte";
    static final String PRESS = "sensor.luftdruck_meereshohe_garagendach";
    static final String PRESS_TREND = "sensor.luftdruck_tendenz_3h_garagendach";
    static final String BATT = P + "batterie";
    static final String SUN = "sun.sun";

    private static final String[] ENTITIES = {
            TEMP, DEW, CHILL, WIND, GUST, DIR, DIR_TXT, BFT, HUM, ABS_HUM,
            RAIN_DAY, RAIN_MONTH, WET, PRESS, PRESS_TREND, BATT, SUN
    };

    private static final int BG = 0xFF111214;
    private static final int TILE = 0xFF1C1F26;
    private static final int TILE_WET = 0xFF1A2A40;
    private static final int TXT = 0xFFE8EAED;
    private static final int TXT2 = 0xFFBDC1C6;
    private static final int TXT3 = 0xFF9AA0A6;
    private static final int BLUE = 0xFF8AB4F8;
    private static final int RED = 0xFFF28B82;
    private static final int GREEN = 0xFF81C995;
    private static final int SUN_YELLOW = 0xFFFDD663;
    private static final int SUN_ORANGE = 0xFFF29B5A;

    private static final long POLL_MS = 30_000;
    private static final long RETRY_MS = 8_000;
    /** Tablet-Sensoren (Akku, Licht, WLAN) an HA melden. */
    private static final long REPORT_MS = 60_000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Map<String, JSONObject> states = new ConcurrentHashMap<>();
    private volatile long lastOk = 0, lastReport = 0;
    private volatile float lux = Float.NaN;
    private HaReporter reporter;
    private SensorManager sensors;
    private volatile String lastError = null;
    private boolean running = false;
    private float density;

    private TextView tempVal, tempSub;
    private TextView windLabel, windVal, windSub, windDir;
    private ArrowView arrow;
    private TextView humVal, humSub;
    private LinearLayout rainTile;
    private TextView rainLabel, rainVal, rainSub;
    private TextView pressVal, pressArrow, pressSub;
    private TextView sunRise, sunSet;
    private TextView status;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            io.execute(MainActivity.this::fetch);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        density = getResources().getDisplayMetrics().density;
        reporter = new HaReporter(this);
        // Bluetooth-Proxy für HA/Bermuda (pausiert sich selbst, wenn das WLAN leidet)
        BtProxy.get(this).start();
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        if (Config.token(this).isEmpty()) Config.importTokenFile(this);
        if (Config.token(this).isEmpty()) {
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        running = true;
        Sensor light = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
        if (light != null) sensors.registerListener(this, light, SensorManager.SENSOR_DELAY_NORMAL);
        ui.removeCallbacks(poll);
        ui.post(poll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        running = false;
        ui.removeCallbacks(poll);
        if (sensors != null) sensors.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_LIGHT) lux = e.values[0];
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    public void onBackPressed() {
        // Kiosk: Zurück-Taste ignorieren
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    // ---------------------------------------------------------------- Daten

    private String httpGet(String path) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(Config.url(this) + path).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Authorization", "Bearer " + Config.token(this));
        c.setRequestProperty("Content-Type", "application/json");
        try {
            int code = c.getResponseCode();
            if (code == 401) throw new Exception("Token ungültig (401)");
            if (code != 200) throw new Exception("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private void fetch() {
        boolean ok = true;
        for (String id : ENTITIES) {
            try {
                states.put(id, new JSONObject(httpGet("/api/states/" + id)));
            } catch (Exception e) {
                // einzelne fehlende Entität ist kein Verbindungsfehler
                String m = String.valueOf(e.getMessage());
                if (!m.startsWith("HTTP 404")) {
                    ok = false;
                    lastError = m;
                    break;
                }
            }
        }
        long now = System.currentTimeMillis();
        if (ok) {
            lastOk = now;
            lastError = null;
            if (now - lastReport > REPORT_MS) {
                lastReport = now;
                reporter.report(lux);
            }
        }
        BtProxy.get(this).reportNetwork(ok);
        final boolean fOk = ok;
        ui.post(() -> {
            render();
            if (running) ui.postDelayed(poll, fOk ? POLL_MS : RETRY_MS);
        });
    }

    private static final SimpleDateFormat ISO_IN;

    static {
        ISO_IN = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        ISO_IN.setTimeZone(TimeZone.getTimeZone("UTC"));
    }

    /** HA liefert Zeitstempel in UTC ("2026-11-29T23:00:00.123+00:00"). */
    static long parseUtc(String s) {
        try {
            synchronized (ISO_IN) {
                return ISO_IN.parse(s.substring(0, 19)).getTime();
            }
        } catch (Exception e) {
            return 0;
        }
    }

    private String state(String id) {
        JSONObject o = states.get(id);
        return o == null ? "" : o.optString("state", "");
    }

    private double num(String id) {
        try {
            return Double.parseDouble(state(id));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private String attr(String id, String key) {
        JSONObject o = states.get(id);
        if (o == null) return "";
        JSONObject a = o.optJSONObject("attributes");
        return a == null ? "" : a.optString(key, "");
    }

    // ---------------------------------------------------------------- Anzeige

    private static String f1(double v) {
        return Double.isNaN(v) ? "–" : String.format(Locale.GERMANY, "%.1f", v);
    }

    private static String f0(double v) {
        return Double.isNaN(v) ? "–" : String.valueOf(Math.round(v));
    }

    private CharSequence big(String value, String unit, int color) {
        SpannableStringBuilder s = new SpannableStringBuilder(value);
        s.setSpan(new ForegroundColorSpan(color), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int p = s.length();
        s.append(" ").append(unit);
        s.setSpan(new RelativeSizeSpan(0.45f), p, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(TXT3), p, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    private static int tempColor(double t) {
        if (Double.isNaN(t)) return TXT;
        if (t < 0) return 0xFF8AB4F8;
        if (t < 10) return 0xFF78D9EC;
        if (t < 20) return 0xFF81C995;
        if (t < 28) return 0xFFFDD663;
        return 0xFFF28B82;
    }

    private String localTime(String utcIso) {
        long t = parseUtc(utcIso);
        if (t == 0) return "–";
        return new SimpleDateFormat("HH:mm", Locale.GERMANY).format(new Date(t));
    }

    private void render() {
        double t = num(TEMP);
        tempVal.setText(big(f1(t), "°C", tempColor(t)));
        tempSub.setText("gefühlt " + f1(num(CHILL)) + " °C\nTaupunkt " + f1(num(DEW)) + " °C");

        double w = num(WIND), g = num(GUST);
        String bft = state(BFT);
        windLabel.setText(bft.isEmpty() ? "WIND" : "WIND · " + bft + " BFT");
        windVal.setText(big(Double.isNaN(w) ? "–" : String.valueOf(Math.round(w * 3.6)), "km/h", TXT));
        windSub.setText("Böen " + (Double.isNaN(g) ? "–" : String.valueOf(Math.round(g * 3.6))) + " km/h");
        windDir.setText(state(DIR_TXT));
        arrow.setDirection((float) num(DIR));

        humVal.setText(big(f0(num(HUM)), "%", TXT));
        double ah = num(ABS_HUM);
        humSub.setText(Double.isNaN(ah) ? "" : "absolut " + f1(ah) + " g/m³");

        boolean wet = "on".equals(state(WET));
        setTileColor(rainTile, wet ? TILE_WET : TILE);
        rainLabel.setTextColor(wet ? BLUE : TXT3);
        rainVal.setText(big(f1(num(RAIN_DAY)), "mm", TXT));
        rainSub.setText((wet ? "nass · " : "") + "Monat " + f1(num(RAIN_MONTH)) + " mm");
        rainSub.setTextColor(wet ? BLUE : TXT2);

        double p = num(PRESS), pt = num(PRESS_TREND);
        pressVal.setText(big(f0(p), "hPa", TXT));
        String delta = Double.isNaN(pt) ? "" : (pt > 0 ? "+" : "") + f1(pt) + " hPa in 3 Std.";
        if (Double.isNaN(pt)) {
            pressArrow.setText("");
            pressSub.setTextColor(TXT2);
            pressSub.setText("Tendenz wird ermittelt");
        } else if (pt >= 1.0) {
            pressArrow.setText("↗");
            pressArrow.setTextColor(GREEN);
            pressSub.setTextColor(GREEN);
            pressSub.setText("steigt · " + delta);
        } else if (pt <= -1.0) {
            pressArrow.setText("↘");
            pressArrow.setTextColor(RED);
            pressSub.setTextColor(RED);
            pressSub.setText("fällt · " + delta);
        } else {
            pressArrow.setText("→");
            pressArrow.setTextColor(TXT3);
            pressSub.setTextColor(TXT2);
            pressSub.setText("gleichbleibend · " + delta);
        }

        sunRise.setText(localTime(attr(SUN, "next_rising")));
        sunSet.setText(localTime(attr(SUN, "next_setting")));

        // Status: Verbindung und Stationsbatterie
        long age = System.currentTimeMillis() - lastOk;
        double batt = num(BATT);
        if (lastOk == 0 && lastError != null) {
            status.setTextColor(RED);
            status.setText("Keine Verbindung: " + lastError);
        } else if (lastOk == 0) {
            status.setTextColor(TXT3);
            status.setText("Verbinde …");
        } else if (age > 3 * POLL_MS) {
            status.setTextColor(RED);
            status.setText("Keine Verbindung seit " + new SimpleDateFormat("HH:mm", Locale.GERMANY)
                    .format(new Date(lastOk)) + (lastError != null ? " – " + lastError : ""));
        } else if (!Double.isNaN(batt) && batt < 20) {
            status.setTextColor(0xFFFDD663);
            status.setText("Wetterstation: Batterie " + f0(batt) + " %");
        } else {
            status.setTextColor(TXT3);
            status.setText("Wetterstation Garagendach");
        }

        // nachts dunkler
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        float want = "below_horizon".equals(state(SUN)) ? 0.08f : 0.8f;
        if (lp.screenBrightness != want) {
            lp.screenBrightness = want;
            getWindow().setAttributes(lp);
        }
    }

    // ---------------------------------------------------------------- Layout

    private int dp(float v) {
        return Math.round(v * density);
    }

    private void setTileColor(View v, int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(14));
        v.setBackground(d);
    }

    private LinearLayout tile() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(10), dp(16), dp(10));
        setTileColor(l, TILE);
        return l;
    }

    private TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(16, TXT3);
        t.setText(s);
        t.setLetterSpacing(0.08f);
        return t;
    }

    private LinearLayout.LayoutParams weight(float w, boolean horizontal) {
        LinearLayout.LayoutParams lp = horizontal
                ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, w)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, w);
        int m = dp(4);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    private View spacer() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, 0, 1f));
        return v;
    }

    /** Kachel: Beschriftung oben, großer Wert mittig, Zusatzzeile unten. */
    private LinearLayout valueTile(TextView labelView, TextView valueView, TextView subView) {
        LinearLayout l = tile();
        l.addView(labelView);
        l.addView(spacer());
        l.addView(valueView);
        l.addView(spacer());
        l.addView(subView);
        return l;
    }

    /** Zeile im Sonnen-Kachel: gezeichnetes Symbol, Beschriftung, Uhrzeit. */
    private LinearLayout sunRow(boolean rising, String name, TextView time) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(new SunIconView(this, rising, rising ? SUN_YELLOW : SUN_ORANGE),
                new LinearLayout.LayoutParams(dp(52), dp(44)));
        TextView n = text(18, TXT3);
        n.setText(name);
        n.setPadding(dp(12), 0, 0, 0);
        r.addView(n, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(time);
        return r;
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(4), dp(4), dp(4), dp(4));

        // ---- linke Spalte: Uhr, Sonne
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(dp(330), LinearLayout.LayoutParams.MATCH_PARENT);
        root.addView(left, leftLp);

        LinearLayout clock = tile();
        clock.setGravity(Gravity.CENTER_HORIZONTAL);
        TextClock time = new TextClock(this);
        time.setFormat24Hour("HH:mm");
        time.setFormat12Hour("HH:mm");
        time.setTextSize(92);
        time.setTextColor(TXT);
        time.setIncludeFontPadding(false);
        time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d. MMMM");
        date.setFormat12Hour("EEEE, d. MMMM");
        date.setTextSize(20);
        date.setTextColor(TXT2);
        status = text(14, TXT3);
        status.setGravity(Gravity.CENTER);
        clock.addView(spacer());
        clock.addView(time);
        clock.addView(date);
        clock.addView(spacer());
        clock.addView(status);
        clock.setOnLongClickListener(v -> {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        });
        left.addView(clock, weight(1.3f, false));

        // Sonne: Symbol + Wort + Uhrzeit, je eine Zeile
        LinearLayout sun = tile();
        sun.setGravity(Gravity.CENTER_VERTICAL);
        sunRise = text(32, TXT);
        sunSet = text(32, TXT);
        sun.addView(spacer());
        sun.addView(sunRow(true, "Aufgang", sunRise));
        sun.addView(spacer());
        sun.addView(sunRow(false, "Untergang", sunSet));
        sun.addView(spacer());
        left.addView(sun, weight(1f, false));

        // ---- rechte Seite: oben Luftdruck (groß) + Temperatur, unten Wind, Regen, Feuchte
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        root.addView(right, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        right.addView(row1, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.25f));

        LinearLayout press = tile();
        press.addView(label("LUFTDRUCK"));
        press.addView(spacer());
        LinearLayout pressLine = new LinearLayout(this);
        pressLine.setOrientation(LinearLayout.HORIZONTAL);
        pressLine.setGravity(Gravity.CENTER_VERTICAL);
        pressVal = text(64, TXT);
        pressArrow = text(56, TXT3);
        pressArrow.setPadding(dp(14), 0, 0, 0);
        pressLine.addView(pressVal);
        pressLine.addView(pressArrow);
        press.addView(pressLine);
        press.addView(spacer());
        pressSub = text(19, TXT2);
        press.addView(pressSub);
        row1.addView(press, weight(1.3f, true));

        tempVal = text(50, TXT);
        tempSub = text(17, TXT2);
        tempSub.setSingleLine(false);
        tempSub.setLineSpacing(dp(3), 1f);
        row1.addView(valueTile(label("TEMPERATUR"), tempVal, tempSub), weight(1f, true));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        right.addView(row2, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Wind: Werte links, Pfeil rechts
        LinearLayout windTile = tile();
        windTile.setOrientation(LinearLayout.HORIZONTAL);
        windTile.setPadding(0, 0, 0, 0);
        windLabel = label("WIND");
        windVal = text(40, TXT);
        windSub = text(16, TXT2);
        LinearLayout windText = valueTile(windLabel, windVal, windSub);
        windText.setBackground(null);
        windText.setPadding(dp(14), dp(10), 0, dp(10));
        windTile.addView(windText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout windRose = new LinearLayout(this);
        windRose.setOrientation(LinearLayout.VERTICAL);
        windRose.setGravity(Gravity.CENTER);
        windRose.setPadding(0, dp(8), dp(8), dp(8));
        arrow = new ArrowView(this);
        windRose.addView(arrow, new LinearLayout.LayoutParams(dp(52), dp(52)));
        windDir = text(17, TXT2);
        windDir.setGravity(Gravity.CENTER);
        windRose.addView(windDir, new LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.WRAP_CONTENT));
        windTile.addView(windRose, new LinearLayout.LayoutParams(dp(68), LinearLayout.LayoutParams.MATCH_PARENT));
        row2.addView(windTile, weight(1.15f, true));

        rainLabel = label("REGEN HEUTE");
        rainVal = text(40, TXT);
        rainSub = text(16, TXT2);
        rainTile = valueTile(rainLabel, rainVal, rainSub);
        row2.addView(rainTile, weight(1f, true));

        humVal = text(40, TXT);
        humSub = text(16, TXT2);
        row2.addView(valueTile(label("LUFTFEUCHTE"), humVal, humSub), weight(1f, true));

        root.setOnSystemUiVisibilityChangeListener(v -> ui.postDelayed(this::hideSystemUi, 2000));
        return root;
    }
}
