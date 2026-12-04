package de.ha.wettertablet;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

import java.util.Calendar;

/**
 * Weckt das Display am Ende der Nachtabschaltung: schaltet den Bildschirm per Wakelock ein
 * und holt die Wetteranzeige nach vorn (sie hält ihn danach selbst wach).
 */
public class WakeReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent i) {
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        @SuppressWarnings("deprecation")
        PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "wetter:wecken");
        wl.acquire(10_000);
        c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** Wecker auf das nächste Ende der Nachtabschaltung (Stunde {@code untilHour}, :00:30) stellen. */
    static void schedule(Context c, int untilHour) {
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, untilHour);
        t.set(Calendar.MINUTE, 0);
        t.set(Calendar.SECOND, 30);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis()) t.add(Calendar.DAY_OF_MONTH, 1);
        scheduleAt(c, t.getTimeInMillis());
    }

    static void scheduleAt(Context c, long when) {
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, WakeReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.setExact(AlarmManager.RTC_WAKEUP, when, pi);
    }
}
