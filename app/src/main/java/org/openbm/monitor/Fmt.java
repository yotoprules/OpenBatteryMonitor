package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.Context;
import android.text.format.DateFormat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Words and numbers as the screens show them. */
final class Fmt {
    static final double MILES = .621371;
    private final java.text.DateFormat clock;
    private final Settings cfg;

    Fmt(Context c, Settings cfg) { this.cfg = cfg; clock = DateFormat.getTimeFormat(c); }

    static String f(double v, int places) { return String.format(Locale.US, "%." + places + "f", v); }
    static String volts(double v) { return f(v, 2) + " V"; }

    private static String pattern(long t, String skeleton) {
        return new SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton).replace('c', 'E'), Locale.getDefault()).format(new Date(t));
    }
    static String date(long t) { return pattern(t, "EEEdMMM"); }
    static String shortDate(long t) { return pattern(t, "dMMM"); }
    static String weekday(long t) { return pattern(t, "EEE"); }
    static String iso(long t) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(t)); }
    static String iso24(long t) { return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(t)); }
    String time(long t) { return clock.format(new Date(t)); }
    String when(long t) { return date(t) + ", " + time(t); }

    static String duration(double min) {
        long m = Math.round(min);
        return m < 60 ? m + " min" : m / 60 + " h " + m % 60 + " min";
    }

    static String ago(long t) {
        double m = (System.currentTimeMillis() - t) / 60000.0;
        if (m < 1) return "just now";
        if (m < 59.5) return Math.round(m) + " min ago";
        if (m < 1410) return Math.round(m / 60) + " h ago";
        long d = Math.round(m / 1440);
        return d + (d == 1 ? " day ago" : " days ago");
    }

    /** Accepts a decimal comma. */
    static double num(String s, double otherwise) {
        try {
            double v = Double.parseDouble(s.trim().replace(',', '.'));
            return Double.isNaN(v) || Double.isInfinite(v) ? otherwise : v;
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    /** Without needless zeros: 7, 1.45. */
    static String plain(double v) {
        String s = f(v, 2);
        return s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
    }

    String temp(double c) { return c == Proto.NO_TEMP ? "–" : cfg.fahrenheit() ? Math.round(c * 1.8 + 32) + " °F" : Math.round(c) + " °C"; }
    String distance(double km, int places) { return f(cfg.miles() ? km * MILES : km, places) + (cfg.miles() ? " miles" : " km"); }
    String money(double v) { return cfg.currency + f(v, 2); }
    /** Litres per 100 km to miles per gallon, and back. */
    static double mpg(double l) { return 282.481 / l; }

    /** Quoted where needed; a leading = + - @ in typed text would run as a formula in a spreadsheet. */
    static String csv(String v, boolean typed) {
        if (typed && v.matches("(?s)^[=+\\-@].*")) v = "'" + v;
        return v.matches("(?s).*[\",\r\n].*") ? '"' + v.replace("\"", "\"\"") + '"' : v;
    }

    static String fileName(Device d, String kind, long t, String ending) {
        String n = d.name.replaceAll("[^\\p{L}\\p{N} _-]", "").trim();
        return (n.isEmpty() ? "battery" : n) + "-" + kind + "-" + iso(t) + ending;
    }
}
