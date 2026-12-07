package de.ha.wettertablet;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Meldet Tablet-Sensoren an Home Assistant – über dieselbe Schnittstelle wie die
 * offizielle Companion-App (mobile_app). In HA erscheint ein Gerät „Wetter-Tablet“ mit
 * Akkustand, Laden, Helligkeit, WLAN-Signal und dem Zeitpunkt der letzten Meldung.
 * Alle Aufrufe laufen im Hintergrund-Thread der MainActivity.
 */
final class HaReporter {
    private static final String TAG = "HaReporter";
    private static final String APP_VERSION = "3.0";

    private final Context ctx;
    private boolean sensorsRegistered = false;

    HaReporter(Context c) {
        ctx = c.getApplicationContext();
    }

    private SharedPreferences prefs() {
        return ctx.getSharedPreferences("mobile_app", Context.MODE_PRIVATE);
    }

    /** Einmal pro Aufruf: ggf. registrieren, Sensoren anlegen, aktuelle Werte senden. */
    void report(float lux) {
        try {
            String hook = prefs().getString("webhook_id", "");
            if (hook.isEmpty()) {
                hook = register();
                sensorsRegistered = false;
            }
            if (!sensorsRegistered) {
                registerSensors(hook);
                sensorsRegistered = true;
            }
            int code = post("/api/webhook/" + hook, update(lux).toString(), false);
            if (code == 410 || code == 404) {
                // Gerät wurde in HA gelöscht → beim nächsten Mal neu registrieren
                prefs().edit().remove("webhook_id").apply();
                sensorsRegistered = false;
            }
        } catch (Exception e) {
            Log.w(TAG, "Meldung an HA fehlgeschlagen: " + e.getMessage());
        }
    }

    /** Beim Herunterfahren oder Standby: nur „Eingeschaltet = aus“ senden, kurz und ohne Registrierung. */
    void reportOff() {
        try {
            String hook = prefs().getString("webhook_id", "");
            if (hook.isEmpty()) return;
            JSONArray a = new JSONArray();
            a.put(item("binary_sensor", "powered_on", false, "mdi:power-off"));
            JSONObject b = new JSONObject();
            b.put("type", "update_sensor_states");
            b.put("data", a);
            post("/api/webhook/" + hook, b.toString(), false);
            Log.i(TAG, "Ausschalten gemeldet");
        } catch (Exception e) {
            Log.w(TAG, "Ausschalten nicht gemeldet: " + e.getMessage());
        }
    }

    private String register() throws Exception {
        JSONObject b = new JSONObject();
        b.put("device_id", Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID));
        b.put("app_id", "de.ha.wettertablet");
        b.put("app_name", "Wetter-Tablet");
        b.put("app_version", APP_VERSION);
        b.put("device_name", "Wetter-Tablet");
        b.put("manufacturer", Build.MANUFACTURER);
        b.put("model", Build.MODEL);
        b.put("os_name", "Android");
        b.put("os_version", Build.VERSION.RELEASE);
        b.put("supports_encryption", false);
        b.put("app_data", new JSONObject());
        String r = postForBody("/api/mobile_app/registrations", b.toString());
        String hook = new JSONObject(r).getString("webhook_id");
        prefs().edit().putString("webhook_id", hook).apply();
        Log.i(TAG, "bei HA registriert");
        return hook;
    }

    private void registerSensors(String hook) throws Exception {
        sensor(hook, "sensor", "battery_level", "Akku", "battery", "%", "measurement", null, "mdi:battery");
        sensor(hook, "binary_sensor", "battery_charging", "Lädt", "battery_charging", null, null, null, "mdi:battery-charging");
        sensor(hook, "sensor", "light", "Helligkeit", "illuminance", "lx", "measurement", null, "mdi:brightness-5");
        sensor(hook, "sensor", "wifi_signal", "WLAN-Signal", "signal_strength", "dBm", "measurement", "diagnostic", "mdi:wifi");
        sensor(hook, "binary_sensor", "powered_on", "Eingeschaltet", "power", null, null, "diagnostic", "mdi:power");
        sensor(hook, "sensor", "last_report", "Letzte Meldung", "timestamp", null, null, "diagnostic", "mdi:clock-check-outline");
    }

    private void sensor(String hook, String type, String id, String name, String deviceClass, String unit,
                        String stateClass, String category, String icon) throws Exception {
        JSONObject d = new JSONObject();
        d.put("type", type);
        d.put("unique_id", id);
        d.put("name", name);
        d.put("device_class", deviceClass);
        if (unit != null) d.put("unit_of_measurement", unit);
        if (stateClass != null) d.put("state_class", stateClass);
        if (category != null) d.put("entity_category", category);
        d.put("icon", icon);
        d.put("state", JSONObject.NULL);
        JSONObject b = new JSONObject();
        b.put("type", "register_sensor");
        b.put("data", d);
        post("/api/webhook/" + hook, b.toString(), true);
    }

    private JSONObject update(float lux) throws Exception {
        Intent bat = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = -1;
        boolean charging = false;
        if (bat != null) {
            int l = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int s = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (l >= 0 && s > 0) level = Math.round(l * 100f / s);
            int st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
        }
        Integer rssi = null;
        try {
            WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
            if (wi != null && wi.getNetworkId() != -1) rssi = wi.getRssi();
        } catch (Exception ignored) {
            // ohne WLAN-Info weiter
        }
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'+00:00'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));

        JSONArray a = new JSONArray();
        a.put(item("sensor", "battery_level", level >= 0 ? (Object) level : JSONObject.NULL,
                level >= 0 ? batteryIcon(level, charging) : "mdi:battery-unknown"));
        a.put(item("binary_sensor", "battery_charging", charging, charging ? "mdi:battery-charging" : "mdi:power-plug-off"));
        a.put(item("sensor", "light", Float.isNaN(lux) ? JSONObject.NULL : (Object) Math.round(lux), "mdi:brightness-5"));
        a.put(item("sensor", "wifi_signal", rssi == null ? JSONObject.NULL : (Object) rssi, "mdi:wifi"));
        a.put(item("binary_sensor", "powered_on", true, "mdi:power"));
        a.put(item("sensor", "last_report", iso.format(new Date()), "mdi:clock-check-outline"));
        JSONObject b = new JSONObject();
        b.put("type", "update_sensor_states");
        b.put("data", a);
        return b;
    }

    private static JSONObject item(String type, String id, Object state, String icon) throws Exception {
        JSONObject o = new JSONObject();
        o.put("type", type);
        o.put("unique_id", id);
        o.put("state", state);
        o.put("icon", icon);
        return o;
    }

    private static String batteryIcon(int level, boolean charging) {
        int step = Math.max(10, Math.min(100, Math.round(level / 10f) * 10));
        if (charging) return step == 100 ? "mdi:battery-charging-100" : "mdi:battery-charging-" + step;
        return step == 100 ? "mdi:battery" : "mdi:battery-" + step;
    }

    // ---------------------------------------------------------------- HTTP

    private int post(String path, String body, boolean mustSucceed) throws Exception {
        HttpURLConnection c = open(path, body);
        try {
            int code = c.getResponseCode();
            if (mustSucceed && (code < 200 || code >= 300)) throw new Exception("HTTP " + code + " bei " + path);
            return code;
        } finally {
            c.disconnect();
        }
    }

    private String postForBody(String path, String body) throws Exception {
        HttpURLConnection c = open(path, body);
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code + " bei " + path);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private HttpURLConnection open(String path, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(Config.url(ctx) + path).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Authorization", "Bearer " + Config.token(ctx));
        c.setRequestProperty("Content-Type", "application/json");
        byte[] data = body.getBytes("UTF-8");
        c.setFixedLengthStreamingMode(data.length);
        OutputStream o = c.getOutputStream();
        o.write(data);
        o.close();
        return c;
    }
}
