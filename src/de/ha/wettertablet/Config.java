package de.ha.wettertablet;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** Gespeicherte Einstellungen: HA-Adresse und langlebiges Zugangstoken. */
final class Config {
    static final String DEFAULT_URL = "http://192.168.0.112:8123";
    /** Token-Datei zum bequemen Einspielen per "adb push"; wird nach dem Import gelöscht. */
    static final String TOKEN_FILE = "Download/ha_token.txt";

    private Config() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("config", Context.MODE_PRIVATE);
    }

    static String url(Context c) {
        String u = prefs(c).getString("url", DEFAULT_URL).trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    static String token(Context c) {
        return prefs(c).getString("token", "").trim();
    }

    static void save(Context c, String url, String token) {
        prefs(c).edit().putString("url", url.trim()).putString("token", token.trim()).apply();
    }

    /**
     * Bluetooth-Proxy für HA/Bermuda – standardmäßig aus: Beim Odys Sense 7 teilen sich WLAN und
     * Bluetooth einen Funkchip, beim Scannen bricht das WLAN nach 10–40 s ab.
     */
    static boolean btProxy(Context c) {
        return prefs(c).getBoolean("bt_proxy", false);
    }

    static void setBtProxy(Context c, boolean on) {
        prefs(c).edit().putBoolean("bt_proxy", on).commit();
    }

    static final String THEME_DARK = "dark", THEME_LIGHT = "light", THEME_AUTO = "auto";

    /** Design: dunkel, hell (Creme) oder automatisch (tags hell, nachts dunkel). */
    static String themeMode(Context c) {
        SharedPreferences p = prefs(c);
        if (p.contains("theme")) return p.getString("theme", THEME_DARK);
        // frühere Einstellung (nur hell/dunkel) übernehmen
        return p.getBoolean("light_theme", false) ? THEME_LIGHT : THEME_DARK;
    }

    static void setThemeMode(Context c, String mode) {
        prefs(c).edit().putString("theme", mode).apply();
    }

    /** Liest /sdcard/Download/ha_token.txt, speichert das Token und löscht die Datei. */
    static boolean importTokenFile(Context c) {
        File f = new File(Environment.getExternalStorageDirectory(), TOKEN_FILE);
        if (!f.isFile()) return false;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String t = r.readLine();
            if (t == null || t.trim().length() < 20) return false;
            save(c, url(c), t.trim());
        } catch (Exception e) {
            return false;
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        return true;
    }
}
