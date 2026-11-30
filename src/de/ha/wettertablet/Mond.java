package de.ha.wettertablet;

import java.util.Calendar;

/**
 * Mondphase ohne Internet: Zeitpunkte von Neu- und Vollmond nach Meeus („Astronomical
 * Algorithms“, Kap. 49) mit den größten Korrekturtermen – genau auf wenige Minuten.
 */
final class Mond {
    private Mond() {}

    private static final double SYNODISCH = 29.530588861;

    /** Julianisches Datum → Millisekunden seit 1970 (UTC). */
    private static long ms(double jd) {
        return Math.round((jd - 2440587.5) * 86400000.0);
    }

    private static double jd(long ms) {
        return ms / 86400000.0 + 2440587.5;
    }

    /**
     * Zeitpunkt der Phase k (ganzzahlig = Neumond, +0.5 = Vollmond; k = 0 ist der Neumond
     * vom 6. Januar 2000), in ms seit 1970.
     */
    static long phase(double k) {
        double t = k / 1236.85;
        double jde = 2451550.09766 + SYNODISCH * k + 0.00015437 * t * t;
        double m = Math.toRadians(2.5534 + 29.10535670 * k);
        double mm = Math.toRadians(201.5643 + 385.81693528 * k);
        double f = Math.toRadians(160.7108 + 390.67050284 * k);
        double e = 1 - 0.002516 * t;
        boolean voll = Math.abs(k - Math.floor(k) - 0.5) < 0.01;
        if (voll) {
            jde += -0.40614 * Math.sin(mm) + 0.17302 * e * Math.sin(m) + 0.01614 * Math.sin(2 * mm)
                    + 0.01043 * Math.sin(2 * f) + 0.00734 * e * Math.sin(mm - m) - 0.00515 * e * Math.sin(mm + m)
                    + 0.00209 * e * e * Math.sin(2 * m);
        } else {
            jde += -0.40720 * Math.sin(mm) + 0.17241 * e * Math.sin(m) + 0.01608 * Math.sin(2 * mm)
                    + 0.01039 * Math.sin(2 * f) + 0.00739 * e * Math.sin(mm - m) - 0.00514 * e * Math.sin(mm + m)
                    + 0.00208 * e * e * Math.sin(2 * m);
        }
        return ms(jde);
    }

    /** Ungefähre Nummer des letzten Neumonds vor dem Zeitpunkt. */
    private static double kVor(long now) {
        double k = Math.floor((jd(now) - 2451550.09766) / SYNODISCH);
        while (phase(k + 1) <= now) k++;
        while (phase(k) > now) k--;
        return k;
    }

    /** Phase 0…1 (0 = Neumond, 0.5 = Vollmond). */
    static double alter(long now) {
        double k = kVor(now);
        long a = phase(k), b = phase(k + 1);
        return (now - a) / (double) (b - a);
    }

    /** Text für die Anzeige, z. B. „Vollmond in 3 Tagen“, „Heute Vollmond“, „zunehmender Mond“. */
    static String text(Calendar heute) {
        long now = heute.getTimeInMillis();
        double k = kVor(now);
        long voll = phase(k + 0.5);
        if (voll < startOfDay(heute)) voll = phase(k + 1.5);
        long neu = phase(k + 1);
        int tageVoll = tageBis(heute, voll);
        int tageNeu = tageBis(heute, phase(k) >= startOfDay(heute) ? phase(k) : neu);
        if (tageVoll == 0) return "Heute Vollmond";
        if (tageNeu == 0) return "Heute Neumond";
        if (tageVoll == 1) return "Morgen Vollmond";
        if (tageVoll <= 5) return "Vollmond in " + tageVoll + " Tagen";
        double p = alter(now);
        if (p < 0.5) return Math.abs(p - 0.25) < 0.02 ? "Halbmond, zunehmend" : "zunehmender Mond";
        return Math.abs(p - 0.75) < 0.02 ? "Halbmond, abnehmend" : "abnehmender Mond";
    }

    private static long startOfDay(Calendar c) {
        Calendar d = (Calendar) c.clone();
        d.set(Calendar.HOUR_OF_DAY, 0);
        d.set(Calendar.MINUTE, 0);
        d.set(Calendar.SECOND, 0);
        d.set(Calendar.MILLISECOND, 0);
        return d.getTimeInMillis();
    }

    /** Kalendertage von heute bis zum Zeitpunkt (Ortszeit), 0 = heute. */
    private static int tageBis(Calendar heute, long t) {
        long d0 = startOfDay(heute);
        Calendar c = (Calendar) heute.clone();
        c.setTimeInMillis(t);
        return (int) Math.round((startOfDay(c) - d0) / 86400000.0);
    }
}
