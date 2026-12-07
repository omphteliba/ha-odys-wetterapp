package de.ha.wettertablet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Meldet HA beim Ausschalten „Eingeschaltet = aus“, damit dort keine Warnung
 * („meldet sich nicht“, „läuft auf Akku“) für ein absichtlich ausgeschaltetes Tablet kommt.
 */
public class ShutdownReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        final PendingResult pr = goAsync();
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                new HaReporter(app).reportShutdown();
            } finally {
                pr.finish();
            }
        }).start();
    }
}
