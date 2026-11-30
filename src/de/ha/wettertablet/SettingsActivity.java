package de.ha.wettertablet;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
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

        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        setContentView(sv);
    }

    private Button button(String text, Runnable r) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> r.run());
        return b;
    }
}
