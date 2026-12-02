package de.ha.wettertablet;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Einstellungen (langer Druck auf die Uhr): HA-Adresse, Token, Ausstieg aus dem Kiosk.
 * Token alternativ per Datei: adb push token.txt /sdcard/Download/ha_token.txt
 */
public class SettingsActivity extends Activity {
    private EditText url, token;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(16 * d);

        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(pad, pad, pad, pad);

        TextView h = new TextView(this);
        h.setText("Wetter-Tablet – Einstellungen");
        h.setTextSize(22);
        l.addView(h);

        TextView info = new TextView(this);
        info.setText("Home-Assistant-Adresse und ein langlebiges Zugangstoken (HA → Profil → Sicherheit, "
                + "am besten vom Benutzer „tablet“). Alternativ Token-Datei nach "
                + "/sdcard/" + Config.TOKEN_FILE + " kopieren und „Aus Datei laden“ tippen.");
        info.setPadding(0, pad / 2, 0, pad / 2);
        l.addView(info);

        url = new EditText(this);
        url.setSingleLine(true);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(Config.url(this));
        url.setHint(Config.DEFAULT_URL);
        l.addView(url);

        token = new EditText(this);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        token.setTypeface(Typeface.MONOSPACE);
        token.setHint(Config.token(this).isEmpty() ? "Token einfügen" : "Token gespeichert – leer lassen zum Behalten");
        l.addView(token);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        l.addView(row);

        row.addView(button("Speichern", () -> {
            String t = token.getText().toString().trim();
            Config.save(this, url.getText().toString(), t.isEmpty() ? Config.token(this) : t);
            if (Config.token(this).isEmpty()) {
                Toast.makeText(this, "Bitte Token eintragen", Toast.LENGTH_LONG).show();
                return;
            }
            finish();
        }));
        row.addView(button("Aus Datei laden", () -> {
            if (Config.importTokenFile(this)) {
                Toast.makeText(this, "Token übernommen", Toast.LENGTH_LONG).show();
                finish();
            } else {
                Toast.makeText(this, "Keine gültige Datei /sdcard/" + Config.TOKEN_FILE, Toast.LENGTH_LONG).show();
            }
        }));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        l.addView(row2);
        row2.addView(button("Android-Einstellungen", () ->
                startActivity(new Intent(Settings.ACTION_SETTINGS))));
        row2.addView(button("Startbildschirm wählen", () ->
                startActivity(new Intent(Settings.ACTION_HOME_SETTINGS))));
        row2.addView(button("Sensoren testen", () ->
                startActivity(new Intent(this, SensorTestActivity.class))));
        row2.addView(button("Bluetooth testen (stört WLAN)", () ->
                startActivity(new Intent(this, BleTestActivity.class))));

        TextView themeInfo = new TextView(this);
        themeInfo.setText("Design:");
        themeInfo.setPadding(0, pad, 0, 0);
        l.addView(themeInfo);
        LinearLayout themes = new LinearLayout(this);
        themes.setOrientation(LinearLayout.HORIZONTAL);
        l.addView(themes);
        String cur = Config.themeMode(this);
        String[][] modes = {
                {Config.THEME_AUTO, "Automatisch (tags hell, nachts dunkel)"},
                {Config.THEME_LIGHT, "Hell (Creme)"},
                {Config.THEME_DARK, "Dunkel"}};
        for (String[] m : modes) {
            themes.addView(button((m[0].equals(cur) ? "✓ " : "") + m[1], () -> {
                Config.setThemeMode(this, m[0]);
                finish();
            }));
        }

        TextView proxyInfo = new TextView(this);
        proxyInfo.setText("Bluetooth-Proxy für Home Assistant / Bermuda: "
                + (Config.btProxy(this) ? "AN" : "AUS")
                + ". Auf dem Odys Sense 7 stört das Scannen das WLAN (gemeinsamer Funkchip) – "
                + "deshalb standardmäßig aus. Umschalten startet die App neu.");
        proxyInfo.setPadding(0, pad, 0, pad / 2);
        l.addView(proxyInfo);
        l.addView(button(Config.btProxy(this) ? "Bluetooth-Proxy ausschalten" : "Bluetooth-Proxy einschalten",
                this::toggleProxy));

        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        setContentView(sv);
    }

    private void toggleProxy() {
        boolean on = !Config.btProxy(this);
        Config.setBtProxy(this, on);
        if (!on) {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a != null && a.isEnabled()) a.disable();
        }
        // Prozess neu starten, damit der Proxy-Server (Port 6053) sicher startet bzw. weg ist
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_CANCEL_CURRENT);
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        am.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 800, pi);
        finishAffinity();
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    private Button button(String text, Runnable r) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> r.run());
        return b;
    }
}
