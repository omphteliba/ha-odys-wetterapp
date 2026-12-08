package de.ha.wettertablet;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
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
import java.util.HashMap;
import java.util.Iterator;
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
    static final String UV = P + "uv_index";
    static final String SUN = "sun.sun";
    /** Nachricht aus HA (Skript „Nachricht an Wetter-Tablet“); leer = keine. */
    static final String MSG = "input_text.wetter_tablet_nachricht";

    private static final String[] ENTITIES = {
            TEMP, DEW, CHILL, WIND, GUST, DIR, DIR_TXT, BFT, HUM, ABS_HUM,
            RAIN_DAY, RAIN_MONTH, WET, PRESS, PRESS_TREND, BATT, UV, SUN, MSG
    };
    /** Tageswerte (Höchst/Tiefst, stärkste Böe) so oft aus dem HA-Verlauf holen. */
    private static final long HIST_MS = 10 * 60_000L;

    // Farben – je nach Design (dunkel / hell-creme) gesetzt in applyTheme()
    private static int BG, TILE, TILE_WET, TXT, TXT2, TXT3, BLUE, RED, GREEN, SUN_YELLOW, SUN_ORANGE;
    private static int GOLD, WARN, VIOLET, MOON_DARK, MOON_LIT;
    private static int[] TEMP_COLORS;
    /** Design, mit dem die Oberfläche gebaut wurde. */
    private boolean themeLight;

    private static void applyTheme(boolean light) {
        if (light) {
            // helles Creme, kein Weiß; Schrift warm dunkelbraun.
            // Alle Textfarben ≥ 4,5:1, Grafik ≥ 3:1 auf den Kacheln (WCAG 2.1 AA)
            BG = 0xFFE6DCC6;
            TILE = 0xFFF7F0DF;
            TILE_WET = 0xFFDDE8F0;
            TXT = 0xFF2B2620;
            TXT2 = 0xFF4A4339;
            TXT3 = 0xFF6B6256;
            BLUE = 0xFF1F63B5;
            RED = 0xFFB83227;
            GREEN = 0xFF23663D;
            SUN_YELLOW = 0xFF7F6000;
            SUN_ORANGE = 0xFFA84810;
            GOLD = 0xFF765710;
            WARN = 0xFF855800;
            VIOLET = 0xFF7440B8;
            MOON_DARK = 0xFF5E5547;
            MOON_LIT = 0xFFE0B040;
            TEMP_COLORS = new int[]{0xFF1F63B5, 0xFF0A7F94, 0xFF2C7D4F, 0xFFB07A00, 0xFFB83227};
        } else {
            BG = 0xFF111214;
            TILE = 0xFF1C1F26;
            TILE_WET = 0xFF1A2A40;
            TXT = 0xFFE8EAED;
            TXT2 = 0xFFBDC1C6;
            TXT3 = 0xFF9AA0A6;
            BLUE = 0xFF8AB4F8;
            RED = 0xFFF28B82;
            GREEN = 0xFF81C995;
            SUN_YELLOW = 0xFFFDD663;
            SUN_ORANGE = 0xFFF29B5A;
            GOLD = 0xFFE6C687;
            WARN = 0xFFFDD663;
            VIOLET = 0xFFC58AF9;
            MOON_DARK = 0xFF6A7180;
            MOON_LIT = 0xFFF1EBD0;
            TEMP_COLORS = new int[]{0xFF8AB4F8, 0xFF78D9EC, 0xFF81C995, 0xFFFDD663, 0xFFF28B82};
        }
    }

    /** Rohwerte der Station: sind alle „unavailable“, sendet die Station nicht mehr. */
    private static final String[] STATION_RAW = {TEMP, WIND, GUST, DIR, HUM};

    private static final long POLL_MS = 30_000;
    /** Ohne Änderung an einem Rohwert so lange → Station gilt als stumm. */
    private static final long STALE_MS = 60 * 60_000L;
    /** HA so lange nicht erreichbar → Werte grau. */
    private static final long HA_GREY_MS = 5 * 60_000L;
    /** Ältere Werte werden gar nicht mehr gezeigt. */
    private static final long MAX_AGE_MS = 6 * 3600_000L;
    /** Letzte gültige Werte so oft dauerhaft speichern (übersteht Neustart). */
    private static final long SAVE_MS = 5 * 60_000L;
    private static final long RETRY_MS = 8_000;
    /** Tablet-Sensoren (Akku, Licht, WLAN) an HA melden. */
    private static final long REPORT_MS = 60_000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** Letzte gültige Zustände (nie „unavailable“/„unknown“). */
    private final Map<String, JSONObject> states = new ConcurrentHashMap<>();
    private volatile long lastOk = 0, lastReport = 0, lastSave = 0;
    /** Alle Rohwerte der Station melden gerade „unavailable“/„unknown“. */
    private volatile boolean stationDown = false;
    /** Werte beim Zeichnen ausblenden (zu alt). */
    private boolean hideValues = false;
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
    private PressureChart pressChart;
    /** Luftdruck-Verlauf der letzten 24 h: {long[] Zeiten, float[] Werte}. */
    private volatile Object[] pressHist = {new long[0], new float[0]};
    private volatile long lastPressHist = 0;
    private TextView sunRise, sunSet;
    private TextView status;
    /** Gedenk-/Aktions-/Namenstag unter dem Datum. */
    private TextView gedenk;
    private MoonView moon;
    private TextView uvText;
    private TextView tempRange;
    /** Tageswerte seit Mitternacht (NaN = unbekannt) und für welchen Tag sie gelten. */
    private volatile double dayMax = Double.NaN, dayMin = Double.NaN, dayGust = Double.NaN;
    private volatile String histDay = "";
    private volatile long lastHist = 0;
    private TextView moonText;

    /**
     * Schutz vor Nachbildern (LCD-Image-Retention): die ganze Anzeige wandert alle paar Minuten
     * unmerklich um wenige Pixel, damit Kachelränder und Ziffern nie wochenlang auf denselben
     * Pixeln stehen.
     */
    private static final long SHIFT_MS = 3 * 60_000L;
    private static final int[][] SHIFT_STEPS = {
            {0, 0}, {2, 1}, {3, -1}, {1, -3}, {-2, -2}, {-3, 0}, {-2, 2}, {1, 3}, {3, 2}};
    private int shiftIndex = 0;
    private View rootView;
    private final Runnable shifter = new Runnable() {
        @Override
        public void run() {
            shiftIndex = (shiftIndex + 1) % SHIFT_STEPS.length;
            applyShift();
            ui.postDelayed(this, SHIFT_MS);
        }
    };

    private void applyShift() {
        if (rootView == null) return;
        rootView.setTranslationX(dp(SHIFT_STEPS[shiftIndex][0]));
        rootView.setTranslationY(dp(SHIFT_STEPS[shiftIndex][1]));
    }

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
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        // kein FLAG_TURN_SCREEN_ON: es weckt das Display hinter der Sperre sofort wieder auf
        // (Standby per Ein-Taste unmöglich, nachts Sperr-/Entsperr-Klicks). Morgens weckt WakeReceiver.
        density = getResources().getDisplayMetrics().density;
        reporter = new HaReporter(this);
        loadCache();
        // Bluetooth-Proxy für HA/Bermuda (pausiert sich selbst, wenn das WLAN leidet)
        if (Config.btProxy(this)) BtProxy.get(this).start();
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        themeLight = wantLight();
        applyTheme(themeLight);
        setContentView(buildUi());
        initTts();
        registerReceiver(screenOff, new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF));
    }

    /**
     * Standby per Ein-Taste: HA „Eingeschaltet = aus“ melden, sonst kommt nach 15 min
     * „meldet sich nicht“. Nicht in der Nachtabschaltung – dort schaltet die App selbst ab,
     * und HA soll morgens merken, wenn das Tablet nicht aufwacht.
     */
    private final android.content.BroadcastReceiver screenOff = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, Intent i) {
            int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            if (h >= OFF_FROM && h < OFF_UNTIL) return;
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            final android.os.PowerManager.WakeLock wl =
                    pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "wetter:standby");
            wl.acquire(20_000);
            io.execute(() -> {
                try {
                    // verspätetes Signal nach dem Wiedereinschalten ignorieren
                    if (!pm.isInteractive()) reporter.reportOff();
                } finally {
                    if (wl.isHeld()) wl.release();
                }
            });
        }
    };

    @Override
    protected void onDestroy() {
        if (tts != null) tts.shutdown();
        try {
            unregisterReceiver(screenOff);
        } catch (IllegalArgumentException ignored) {
            // war nicht registriert
        }
        super.onDestroy();
    }

    /** Soll gerade das helle Design gelten? Automatik: hell, solange die Sonne über dem Horizont ist. */
    private boolean wantLight() {
        String m = Config.themeMode(this);
        if (Config.THEME_LIGHT.equals(m)) return true;
        if (Config.THEME_DARK.equals(m)) return false;
        String sun = state(SUN);
        if ("above_horizon".equals(sun)) return true;
        if ("below_horizon".equals(sun)) return false;
        return themeLight;   // Sonnenstand noch unbekannt → nicht wechseln
    }

    /** Oberfläche mit den Farben des gewünschten Designs neu aufbauen, falls nötig. */
    private void switchThemeIfNeeded() {
        boolean want = wantLight();
        if (want == themeLight) return;
        themeLight = want;
        applyTheme(themeLight);
        setContentView(buildUi());
        hideSystemUi();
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
        // Design evtl. in den Einstellungen gewechselt
        switchThemeIfNeeded();
        running = true;
        lastReport = 0;   // nach Standby sofort „eingeschaltet“ melden
        Sensor light = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
        if (light != null) sensors.registerListener(this, light, SensorManager.SENSOR_DELAY_NORMAL);
        ui.removeCallbacks(poll);
        ui.post(poll);
        ui.removeCallbacks(shifter);
        ui.postDelayed(shifter, SHIFT_MS);
        ui.removeCallbacks(nightTick);
        ui.post(nightTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        running = false;
        ui.removeCallbacks(poll);
        ui.removeCallbacks(shifter);
        ui.removeCallbacks(nightTick);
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

    // ---------------------------------------------------------------- Nachrichten

    private volatile String msgText = "", msgStamp = "";
    /** Bereits vorgelesene bzw. quittierte Nachricht (über last_changed erkannt). */
    private String spokenStamp = "", dismissedStamp = "";
    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady = false;
    private View msgOverlay;
    private TextView msgBody;

    private void initTts() {
        tts = new android.speech.tts.TextToSpeech(getApplicationContext(), status -> {
            if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                int r = tts.setLanguage(Locale.GERMANY);
                ttsReady = r != android.speech.tts.TextToSpeech.LANG_MISSING_DATA
                        && r != android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED;
                tts.setSpeechRate(0.9f);
            }
        });
    }

    @SuppressWarnings("deprecation")
    private void speak(String text) {
        if (tts != null && ttsReady) tts.speak("Nachricht. " + text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null);
    }

    /** Karte zeigen/verstecken; neue Nachricht einmal vorlesen (nicht während der Nachtabschaltung). */
    private void updateMessage() {
        boolean show = !msgText.isEmpty() && !msgStamp.equals(dismissedStamp);
        msgOverlay.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        if (!msgText.equals(msgBody.getText().toString())) msgBody.setText(msgText);
        if (!msgStamp.equals(spokenStamp) && !nightOff() && ttsReady) {
            spokenStamp = msgStamp;
            speak(msgText);
        }
    }

    /** „Gelesen“: Karte weg und Nachricht in HA leeren. */
    private void dismissMessage() {
        dismissedStamp = msgStamp;
        if (tts != null) tts.stop();
        msgOverlay.setVisibility(View.GONE);
        io.execute(() -> {
            try {
                httpPost("/api/services/input_text/set_value",
                        "{\"entity_id\":\"" + MSG + "\",\"value\":\"\"}");
            } catch (Exception e) {
                android.util.Log.w("Wetter", "Nachricht nicht gelöscht: " + e.getMessage());
            }
        });
    }

    private void httpPost(String path, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(Config.url(this) + path).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Authorization", "Bearer " + Config.token(this));
        c.setRequestProperty("Content-Type", "application/json");
        byte[] b = json.getBytes("UTF-8");
        c.setFixedLengthStreamingMode(b.length);
        try {
            java.io.OutputStream o = c.getOutputStream();
            o.write(b);
            o.close();
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
        } finally {
            c.disconnect();
        }
    }

    private View buildMessageCard() {
        FrameLayout shade = new FrameLayout(this);
        shade.setBackgroundColor((BG & 0x00FFFFFF) | 0xD8000000);
        shade.setClickable(true);   // Wetteranzeige darunter nicht antippbar
        shade.setVisibility(View.GONE);

        LinearLayout card = tile();
        card.setPadding(dp(28), dp(22), dp(28), dp(22));
        card.addView(label("NACHRICHT"));
        msgBody = text(34, TXT);
        msgBody.setSingleLine(false);
        msgBody.setLineSpacing(dp(4), 1f);
        msgBody.setPadding(0, dp(14), 0, dp(20));
        card.addView(msgBody);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        TextView again = msgButton("Nochmal vorlesen", TILE, TXT);
        again.setOnClickListener(v -> speak(msgText));
        TextView ok = msgButton("Gelesen  ✓", BLUE, TILE);
        ok.setOnClickListener(v -> dismissMessage());
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.setMargins(0, 0, dp(16), 0);
        buttons.addView(again, gap);
        buttons.addView(ok);
        card.addView(buttons);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(720), FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        shade.addView(card, lp);
        return shade;
    }

    private TextView msgButton(String text, int bg, int fg) {
        TextView b = text(22, fg);
        b.setText(text);
        b.setPadding(dp(24), dp(14), dp(24), dp(14));
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(10));
        d.setStroke(dp(2), TXT3);
        b.setBackground(d);
        return b;
    }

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

    private static boolean valid(String st) {
        return !st.isEmpty() && !"unavailable".equals(st) && !"unknown".equals(st);
    }

    private void fetch() {
        boolean ok = true;
        Map<String, JSONObject> fresh = new HashMap<>();
        for (String id : ENTITIES) {
            try {
                JSONObject o = new JSONObject(httpGet("/api/states/" + id));
                if (MSG.equals(id)) {
                    String t = o.optString("state", "");
                    msgText = valid(t) ? t : "";
                    msgStamp = o.optString("last_changed", "");
                    continue;
                }
                if (valid(o.optString("state", ""))) fresh.put(id, o);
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
            boolean down = true;
            for (String id : STATION_RAW) if (fresh.containsKey(id)) down = false;
            stationDown = down;
            if (down) {
                // Station stumm: letzte gültige Werte behalten, nur Neues übernehmen (z. B. sun.sun)
                states.putAll(fresh);
            } else {
                // Station sendet: einzelne ausgefallene Werte als „–“ zeigen statt veraltet
                states.keySet().retainAll(fresh.keySet());
                states.putAll(fresh);
            }
            lastOk = now;
            lastError = null;
            if (now - lastSave > SAVE_MS) {
                lastSave = now;
                saveCache();
            }
            if (now - lastReport > REPORT_MS) {
                lastReport = now;
                reporter.report(lux);
            }
            String today = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(now));
            if (!today.equals(histDay) || now - lastHist > HIST_MS) fetchDayStats(today, now);
            if (now - lastPressHist > HIST_MS) fetchPressHistory(now);
        }
        if (Config.btProxy(this)) BtProxy.get(this).reportNetwork(ok);
        final boolean fOk = ok;
        ui.post(() -> {
            render();
            if (running) ui.postDelayed(poll, fOk ? POLL_MS : RETRY_MS);
        });
    }

    /** Luftdruck der letzten 24 h für die Kurve in der Kachel. */
    private void fetchPressHistory(long now) {
        try {
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));
            String start = iso.format(new Date(now - PressureChart.WINDOW_MS)) + "%2B00:00";
            org.json.JSONArray all = new org.json.JSONArray(httpGet("/api/history/period/" + start
                    + "?filter_entity_id=" + PRESS + "&minimal_response&no_attributes"));
            org.json.JSONArray l = all.length() > 0 ? all.getJSONArray(0) : new org.json.JSONArray();
            long[] t = new long[l.length()];
            float[] v = new float[l.length()];
            int n = 0;
            for (int j = 0; j < l.length(); j++) {
                JSONObject o = l.getJSONObject(j);
                try {
                    v[n] = Float.parseFloat(o.optString("state"));
                    String ts = o.optString("last_changed");
                    t[n] = Math.max(iso.parse(ts.substring(0, 19)).getTime(), now - PressureChart.WINDOW_MS);
                    n++;
                } catch (Exception e) {
                    // unavailable/unknown überspringen
                }
            }
            // auf 15-min-Mittel glätten (der Sensor springt in 0,1-hPa-Stufen)
            final long BUCKET = 15 * 60_000L;
            long[] bt = new long[n];
            float[] bv = new float[n];
            int m = 0, cnt = 0;
            long cur = -1;
            float sum = 0;
            for (int j = 0; j < n; j++) {
                long k = t[j] / BUCKET;
                if (k != cur && cnt > 0) {
                    bt[m] = cur * BUCKET + BUCKET / 2;
                    bv[m++] = sum / cnt;
                    sum = 0;
                    cnt = 0;
                }
                cur = k;
                sum += v[j];
                cnt++;
            }
            if (cnt > 0) {
                bt[m] = Math.min(cur * BUCKET + BUCKET / 2, now);
                bv[m++] = sum / cnt;
            }
            pressHist = new Object[]{java.util.Arrays.copyOf(bt, m), java.util.Arrays.copyOf(bv, m)};
            lastPressHist = now;
        } catch (Exception e) {
            // Kurve ist Beiwerk: alte behalten, beim nächsten Abruf erneut versuchen
        }
    }

    /** Höchst-/Tiefsttemperatur und stärkste Böe seit Mitternacht aus /api/history. */
    private void fetchDayStats(String today, long now) {
        try {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.set(java.util.Calendar.HOUR_OF_DAY, 0);
            c.set(java.util.Calendar.MINUTE, 0);
            c.set(java.util.Calendar.SECOND, 0);
            c.set(java.util.Calendar.MILLISECOND, 0);
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));
            String start = iso.format(c.getTime()) + "%2B00:00";
            org.json.JSONArray all = new org.json.JSONArray(httpGet("/api/history/period/" + start
                    + "?filter_entity_id=" + TEMP + "," + GUST + "&minimal_response&no_attributes"));
            double max = Double.NaN, min = Double.NaN, gust = Double.NaN;
            for (int i = 0; i < all.length(); i++) {
                org.json.JSONArray l = all.getJSONArray(i);
                if (l.length() == 0) continue;
                String id = l.getJSONObject(0).optString("entity_id");
                for (int j = 0; j < l.length(); j++) {
                    double v;
                    try {
                        v = Double.parseDouble(l.getJSONObject(j).optString("state"));
                    } catch (NumberFormatException e) {
                        continue;   // unavailable/unknown
                    }
                    if (TEMP.equals(id)) {
                        max = Double.isNaN(max) ? v : Math.max(max, v);
                        min = Double.isNaN(min) ? v : Math.min(min, v);
                    } else if (GUST.equals(id)) {
                        gust = Double.isNaN(gust) ? v : Math.max(gust, v);
                    }
                }
            }
            dayMax = max;
            dayMin = min;
            dayGust = gust;
            histDay = today;
            lastHist = now;
        } catch (Exception e) {
            // Tageswerte sind Beiwerk: beim nächsten Abruf erneut versuchen, alte Werte nur am selben Tag behalten
            if (!today.equals(histDay)) {
                dayMax = dayMin = dayGust = Double.NaN;
            }
        }
    }

    private SharedPreferences cachePrefs() {
        return getSharedPreferences("cache", MODE_PRIVATE);
    }

    private void saveCache() {
        try {
            JSONObject all = new JSONObject();
            for (Map.Entry<String, JSONObject> e : states.entrySet()) all.put(e.getKey(), e.getValue());
            cachePrefs().edit().putString("states", all.toString()).apply();
        } catch (Exception ignored) {
            // Zwischenspeicher ist nur Komfort
        }
    }

    private void loadCache() {
        try {
            JSONObject all = new JSONObject(cachePrefs().getString("states", "{}"));
            for (Iterator<String> it = all.keys(); it.hasNext(); ) {
                String k = it.next();
                states.put(k, all.getJSONObject(k));
            }
        } catch (Exception ignored) {
            // kaputter Zwischenspeicher → ohne starten
        }
    }

    /** Zeitpunkt der letzten Meldung der Station (jüngster Rohwert), 0 = unbekannt. */
    private long stationTime() {
        long t = 0;
        for (String id : STATION_RAW) {
            JSONObject o = states.get(id);
            if (o == null) continue;
            String ts = o.optString("last_reported", "");
            if (ts.isEmpty()) ts = o.optString("last_updated", "");
            t = Math.max(t, parseUtc(ts));
        }
        return t;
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
        if (hideValues && !SUN.equals(id)) return "";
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
        if (t < 0) return TEMP_COLORS[0];
        if (t < 10) return TEMP_COLORS[1];
        if (t < 20) return TEMP_COLORS[2];
        if (t < 28) return TEMP_COLORS[3];
        return TEMP_COLORS[4];
    }

    private String localTime(String utcIso) {
        long t = parseUtc(utcIso);
        if (t == 0) return "–";
        return new SimpleDateFormat("HH:mm", Locale.GERMANY).format(new Date(t));
    }

    /** „14:05“ für heute, sonst „29.11. 14:05“. */
    private static String clockOrDate(long t) {
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.GERMANY);
        boolean today = day.format(new Date(t)).equals(day.format(new Date()));
        return new SimpleDateFormat(today ? "HH:mm" : "dd.MM. HH:mm", Locale.GERMANY).format(new Date(t));
    }

    private void render() {
        switchThemeIfNeeded();   // Automatik: bei Sonnenauf-/-untergang umschalten
        long now = System.currentTimeMillis();
        long dataTs = stationTime();
        long haAge = now - lastOk;
        boolean haDown = lastOk > 0 && haAge > 3 * POLL_MS;
        boolean stationSilent = stationDown || (dataTs > 0 && now - dataTs > STALE_MS);
        // Werte grau, sobald sie nicht mehr aktuell sind – erkennbar auch ohne die Statuszeile zu lesen
        boolean grey = stationSilent || (lastOk == 0 && dataTs > 0) || (lastOk > 0 && haAge > HA_GREY_MS);
        hideValues = dataTs > 0 && now - dataTs > MAX_AGE_MS;
        int vc = grey ? TXT3 : TXT;
        int sc = grey ? TXT3 : TXT2;

        double t = num(TEMP);
        tempVal.setText(big(f1(t), "°C", grey ? TXT3 : tempColor(t)));
        tempSub.setTextColor(sc);
        // laufende Werte einbeziehen, damit Höchst/Tiefst nie hinter dem aktuellen Wert zurückliegen
        double hi = dayMax, lo = dayMin;
        if (!Double.isNaN(t) && !grey) {
            hi = Double.isNaN(hi) ? t : Math.max(hi, t);
            lo = Double.isNaN(lo) ? t : Math.min(lo, t);
        }
        tempRange.setText(Double.isNaN(hi) || hideValues ? "" : "↑ " + f1(hi) + "°\n↓ " + f1(lo) + "°");
        tempRange.setTextColor(sc);
        tempSub.setText("gefühlt " + f1(num(CHILL)) + " °C\nTaupunkt " + f1(num(DEW)) + " °C");

        double w = num(WIND), g = num(GUST);
        String bft = state(BFT);
        windLabel.setText(bft.isEmpty() ? "WIND" : "WIND · " + bft + " BFT");
        windVal.setText(big(Double.isNaN(w) ? "–" : String.valueOf(Math.round(w * 3.6)), "km/h", vc));
        windSub.setTextColor(sc);
        double gMax = dayGust;
        if (!Double.isNaN(g) && !grey) gMax = Double.isNaN(gMax) ? g : Math.max(gMax, g);
        windSub.setText("Böen " + (Double.isNaN(g) ? "–" : String.valueOf(Math.round(g * 3.6))) + " km/h"
                + (Double.isNaN(gMax) || hideValues ? "" : "\nheute max. " + Math.round(gMax * 3.6) + " km/h"));
        windDir.setText(state(DIR_TXT));
        windDir.setTextColor(sc);
        arrow.setColor(grey ? TXT3 : BLUE);
        arrow.setDirection((float) num(DIR));

        humVal.setText(big(f0(num(HUM)), "%", vc));
        humSub.setTextColor(sc);
        double ah = num(ABS_HUM);
        humSub.setText(Double.isNaN(ah) ? "" : "absolut " + f1(ah) + " g/m³");

        boolean wet = !grey && "on".equals(state(WET));
        setTileColor(rainTile, wet ? TILE_WET : TILE);
        rainLabel.setTextColor(wet ? BLUE : TXT3);
        rainVal.setText(big(f1(num(RAIN_DAY)), "mm", vc));
        rainSub.setText((wet ? "nass · " : "") + "Monat " + f1(num(RAIN_MONTH)) + " mm");
        rainSub.setTextColor(wet ? BLUE : sc);

        Object[] ph = pressHist;
        pressChart.setData((long[]) ph[0], (float[]) ph[1]);
        double p = num(PRESS), pt = num(PRESS_TREND);
        pressVal.setText(big(f0(p), "hPa", vc));
        // Klartext statt Zahlen: was die Änderung der letzten 3 Stunden fürs Wetter bedeutet
        if (Double.isNaN(p)) {
            pressArrow.setText("");
            pressSub.setText("");
        } else if (Double.isNaN(pt)) {
            pressArrow.setText("");
            pressSub.setTextColor(sc);
            pressSub.setText("Tendenz wird ermittelt");
        } else if (grey) {
            // veraltete Werte: keine Wetter-Aussage, nur was zuletzt war
            pressArrow.setText(pt >= 1.0 ? "↗" : pt <= -1.0 ? "↘" : "→");
            pressArrow.setTextColor(TXT3);
            pressSub.setTextColor(TXT3);
            pressSub.setText(pt >= 1.0 ? "stieg zuletzt" : pt <= -1.0 ? "fiel zuletzt" : "war zuletzt stabil");
        } else if (pt >= 1.0) {
            pressArrow.setText("↗");
            pressArrow.setTextColor(GREEN);
            pressSub.setTextColor(GREEN);
            pressSub.setText(pt >= 3.0 ? "steigt stark · Wetter bessert sich" : "steigt · Wetter wird freundlicher");
        } else if (pt <= -1.0) {
            pressArrow.setText("↘");
            pressArrow.setTextColor(RED);
            pressSub.setTextColor(RED);
            pressSub.setText(pt <= -6.0 ? "fällt sehr stark · Sturm möglich"
                    : pt <= -3.0 ? "fällt stark · Regen und Wind möglich"
                    : "fällt · Wetter wird schlechter");
        } else {
            pressArrow.setText("→");
            pressArrow.setTextColor(TXT3);
            pressSub.setTextColor(TXT2);
            pressSub.setText(p >= 1020 ? "stabil · ruhiges Wetter bleibt"
                    : p <= 1000 ? "stabil · bleibt unbeständig"
                    : "stabil · Wetter bleibt, wie es ist");
        }

        String gd = Gedenktage.heute();
        if (!gd.equals(gedenk.getText().toString())) gedenk.setText(gd);
        gedenk.setVisibility(gd.isEmpty() ? View.GONE : View.VISIBLE);

        double uv = num(UV);
        if (!grey && !Double.isNaN(uv) && uv >= 3) {
            long u = Math.round(uv);
            String stufe = u >= 11 ? "extrem" : u >= 8 ? "sehr hoch" : u >= 6 ? "hoch" : "mittel";
            int farbe = u >= 11 ? VIOLET : u >= 8 ? RED : u >= 6 ? SUN_ORANGE : SUN_YELLOW;
            uvText.setText("UV-Index " + u + " · " + stufe);
            uvText.setTextColor(farbe);
            uvText.setVisibility(View.VISIBLE);
        } else {
            uvText.setVisibility(View.GONE);
        }

        moon.setPhase(Mond.alter(System.currentTimeMillis()));
        String mt = Mond.text(java.util.Calendar.getInstance());
        if (!mt.equals(moonText.getText().toString())) moonText.setText(mt);

        sunRise.setText(localTime(attr(SUN, "next_rising")));
        sunSet.setText(localTime(attr(SUN, "next_setting")));

        // Status: Verbindung, Station, Stationsbatterie
        double batt = num(BATT);
        String since = "Werte von " + clockOrDate(dataTs);
        if (lastOk == 0 && lastError != null) {
            status.setTextColor(RED);
            status.setText("Keine Verbindung: " + lastError + (dataTs > 0 ? "\n" + since : ""));
        } else if (lastOk == 0) {
            status.setTextColor(TXT3);
            status.setText(dataTs > 0 ? "Verbinde …\n" + since : "Verbinde …");
        } else if (haDown) {
            status.setTextColor(RED);
            status.setText("Keine Verbindung seit " + clockOrDate(lastOk)
                    + (grey && dataTs > 0 ? "\n" + since : ""));
        } else if (stationSilent) {
            status.setTextColor(WARN);
            status.setText(dataTs > 0 ? "Wetterstation sendet nicht\n" + since : "Wetterstation sendet nicht");
        } else if (!Double.isNaN(batt) && batt < 20) {
            status.setTextColor(WARN);
            status.setText("Wetterstation: Batterie " + f0(batt) + " %");
        } else {
            status.setTextColor(TXT3);
            status.setText("Wetterstation Garagendach");
        }

        updateBrightness();
        updateMessage();
    }

    // ---------------------------------------------------------------- Nachtabschaltung

    /**
     * Display aus von 1 bis 7 Uhr: die App hält den Bildschirm dann nicht mehr wach, das System
     * schaltet ihn nach der Zeitsperre (1 min) ab; um 7 Uhr weckt {@link WakeReceiver} ihn wieder.
     * Bis zum Abschalten ist die Anzeige schwarz; Tippen (oder die Ein-Taste) zeigt sie für 1 min.
     */
    private static final int OFF_FROM = 1, OFF_UNTIL = 7;
    private static final long WAKE_MS = 60_000L;
    private View blackout;
    private long wakeUntil = 0;
    private boolean screenReleased = false;

    private boolean nightOff() {
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        return h >= OFF_FROM && h < OFF_UNTIL && System.currentTimeMillis() > wakeUntil;
    }

    private final Runnable nightTick = new Runnable() {
        @Override
        public void run() {
            updateBrightness();
            ui.postDelayed(this, 20_000);
        }
    };

    /** Helligkeit: nachts (Sonne unter) stark gedimmt, 1–7 Uhr schwarz mit Hintergrundlicht aus. */
    private void updateBrightness() {
        boolean off = nightOff();
        if (blackout != null) blackout.setVisibility(off ? View.VISIBLE : View.GONE);
        if (off != screenReleased) {
            screenReleased = off;
            // Nachts darf das Display ausgehen; SHOW_WHEN_LOCKED bleibt, damit die App beim
            // Wecken vor der Sperre erscheint.
            int wakeFlags = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
            if (off) {
                getWindow().clearFlags(wakeFlags);
                WakeReceiver.schedule(this, OFF_UNTIL);
            } else {
                getWindow().addFlags(wakeFlags);
            }
        }
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        float want = off ? 0f : "below_horizon".equals(state(SUN)) ? 0.08f : 0.8f;
        if (lp.screenBrightness != want) {
            lp.screenBrightness = want;
            getWindow().setAttributes(lp);
        }
    }

    // ---------------------------------------------------------------- Layout

    private int dp(float v) {
        return Math.round(v * density);
    }

    static final float CHART_FILL = 0.07f, CHART_LINE = 0.45f;

    /** Mischfarbe: {@code f} = Anteil von {@code b}. */
    static int blend(int a, int b, float f) {
        int r = Math.round(((a >> 16) & 255) * (1 - f) + ((b >> 16) & 255) * f);
        int g = Math.round(((a >> 8) & 255) * (1 - f) + ((b >> 8) & 255) * f);
        int bl = Math.round((a & 255) * (1 - f) + (b & 255) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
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
        SunIconView icon = new SunIconView(this, rising, rising ? SUN_YELLOW : SUN_ORANGE);
        icon.setContentDescription(rising ? "Sonnenaufgang" : "Sonnenuntergang");
        r.addView(icon,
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
        // Fensterhintergrund in Designfarbe: beim Verschieben entsteht kein dunkler Spalt am Rand
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        rootView = root;
        root.post(this::applyShift);
        root.setPadding(dp(4), dp(4), dp(4), dp(4));

        // ---- linke Spalte (schmal, Nebeninfos): Uhr, Datum, Gedenktag, Sonne, Status
        LinearLayout left = tile();
        left.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(dp(276), LinearLayout.LayoutParams.MATCH_PARENT);
        leftLp.setMargins(dp(4), dp(4), dp(4), dp(4));
        root.addView(left, leftLp);

        TextClock time = new TextClock(this);
        time.setFormat24Hour("HH:mm");
        time.setFormat12Hour("HH:mm");
        time.setTextSize(48);
        time.setTextColor(TXT2);
        time.setIncludeFontPadding(false);
        time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d. MMMM");
        date.setFormat12Hour("EEEE, d. MMMM");
        date.setTextSize(18);
        date.setTextColor(TXT2);
        gedenk = text(16, GOLD);
        gedenk.setEllipsize(android.text.TextUtils.TruncateAt.END);
        gedenk.setPadding(0, dp(6), 0, 0);
        status = text(16, TXT3);
        status.setGravity(Gravity.CENTER);
        status.setSingleLine(false);
        status.setMaxLines(2);
        sunRise = text(25, TXT);
        sunSet = text(25, TXT);

        left.addView(time);
        left.addView(date);
        left.addView(gedenk);
        uvText = text(17, SUN_YELLOW);
        uvText.setPadding(0, dp(6), 0, 0);
        uvText.setVisibility(View.GONE);
        left.addView(uvText);
        left.addView(spacer());
        LinearLayout moonRow = new LinearLayout(this);
        moonRow.setOrientation(LinearLayout.HORIZONTAL);
        moonRow.setGravity(Gravity.CENTER_VERTICAL);
        moon = new MoonView(this);
        moon.setColors(MOON_DARK, MOON_LIT);
        moon.setContentDescription("Mondphase");
        moonRow.addView(moon, new LinearLayout.LayoutParams(dp(52), dp(40)));
        moonText = text(18, TXT2);
        moonText.setPadding(dp(12), 0, 0, 0);
        moonRow.addView(moonText);
        left.addView(moonRow);
        View gap0 = new View(this);
        left.addView(gap0, new LinearLayout.LayoutParams(1, dp(14)));
        left.addView(sunRow(true, "Aufgang", sunRise));
        View gap = new View(this);
        left.addView(gap, new LinearLayout.LayoutParams(1, dp(14)));
        left.addView(sunRow(false, "Untergang", sunSet));
        left.addView(spacer());
        left.addView(status);
        left.setOnLongClickListener(v -> {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        });

        // ---- rechte Seite: oben Luftdruck (groß) + Temperatur, unten Wind, Regen, Feuchte
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        root.addView(right, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        right.addView(row1, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.25f));

        LinearLayout press = tile();
        // Verlaufskurve der letzten 24 h blass im Hintergrund (Schrift bleibt ≥ 4,5:1)
        pressChart = new PressureChart(dp(14), dp(2.5f));
        pressChart.setColors(TILE, blend(TILE, TXT, CHART_FILL), blend(TILE, TXT3, CHART_LINE));
        press.setBackground(pressChart);
        press.addView(label("LUFTDRUCK"));
        press.addView(spacer());
        LinearLayout pressLine = new LinearLayout(this);
        pressLine.setOrientation(LinearLayout.HORIZONTAL);
        pressLine.setGravity(Gravity.CENTER_VERTICAL);
        pressVal = text(80, TXT);
        pressArrow = text(64, TXT3);
        pressArrow.setPadding(dp(14), 0, 0, 0);
        pressLine.addView(pressVal);
        pressLine.addView(pressArrow);
        press.addView(pressLine);
        press.addView(spacer());
        pressSub = text(19, TXT2);
        press.addView(pressSub);
        row1.addView(press, weight(1.3f, true));

        tempVal = text(60, TXT);
        tempSub = text(17, TXT2);
        tempSub.setSingleLine(false);
        tempSub.setLineSpacing(dp(3), 1f);
        tempRange = text(17, TXT2);
        tempRange.setSingleLine(false);
        tempRange.setLineSpacing(dp(4), 1f);
        tempRange.setPadding(dp(14), 0, 0, 0);
        LinearLayout tempLine = new LinearLayout(this);
        tempLine.setOrientation(LinearLayout.HORIZONTAL);
        tempLine.setGravity(Gravity.CENTER_VERTICAL);
        tempLine.addView(tempVal);
        tempLine.addView(tempRange);
        LinearLayout tempTile = tile();
        tempTile.addView(label("TEMPERATUR"));
        tempTile.addView(spacer());
        tempTile.addView(tempLine);
        tempTile.addView(spacer());
        tempTile.addView(tempSub);
        row1.addView(tempTile, weight(1f, true));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        right.addView(row2, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Wind: Werte links, Pfeil rechts
        LinearLayout windTile = tile();
        windTile.setOrientation(LinearLayout.HORIZONTAL);
        windTile.setPadding(0, 0, 0, 0);
        windLabel = label("WIND");
        windVal = text(46, TXT);
        windSub = text(16, TXT2);
        windSub.setSingleLine(false);
        LinearLayout windText = valueTile(windLabel, windVal, windSub);
        windText.setBackground(null);
        windText.setPadding(dp(14), dp(10), 0, dp(10));
        windTile.addView(windText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout windRose = new LinearLayout(this);
        windRose.setOrientation(LinearLayout.VERTICAL);
        windRose.setGravity(Gravity.CENTER);
        windRose.setPadding(0, dp(8), dp(8), dp(8));
        arrow = new ArrowView(this);
        arrow.setContentDescription("Windrichtung");
        windRose.addView(arrow, new LinearLayout.LayoutParams(dp(52), dp(52)));
        windDir = text(17, TXT2);
        windDir.setGravity(Gravity.CENTER);
        windRose.addView(windDir, new LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.WRAP_CONTENT));
        windTile.addView(windRose, new LinearLayout.LayoutParams(dp(68), LinearLayout.LayoutParams.MATCH_PARENT));
        row2.addView(windTile, weight(1.15f, true));

        rainLabel = label("REGEN HEUTE");
        rainVal = text(46, TXT);
        rainSub = text(16, TXT2);
        rainTile = valueTile(rainLabel, rainVal, rainSub);
        row2.addView(rainTile, weight(1f, true));

        humVal = text(46, TXT);
        humSub = text(16, TXT2);
        row2.addView(valueTile(label("LUFTFEUCHTE"), humVal, humSub), weight(1f, true));

        root.setOnSystemUiVisibilityChangeListener(v -> ui.postDelayed(this::hideSystemUi, 2000));

        // Schwarze Fläche für die Nachtabschaltung; Tippen weckt die Anzeige für eine Minute
        FrameLayout frame = new FrameLayout(this);
        frame.addView(root);
        msgOverlay = buildMessageCard();
        frame.addView(msgOverlay, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        blackout = new View(this);
        blackout.setBackgroundColor(0xFF000000);
        blackout.setVisibility(View.GONE);
        blackout.setOnClickListener(v -> {
            wakeUntil = System.currentTimeMillis() + WAKE_MS;
            updateBrightness();
        });
        frame.addView(blackout, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        return frame;
    }
}
