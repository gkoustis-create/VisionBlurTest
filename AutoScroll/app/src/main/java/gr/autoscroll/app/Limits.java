package gr.autoscroll.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Μετρητές ημέρας/ώρας και όρια ασφαλείας. Τα "ταβάνια" δεν αλλάζουν από τις ρυθμίσεις. */
final class Limits {
    private Limits() {}

    // Απόλυτα ταβάνια ανά ημέρα (όσο κι αν ζητήσεις στις ρυθμίσεις)
    static int ceilDay(String kind) {
        switch (kind) {
            case "like": return 600;
            case "follow": return 100;
            case "comment": return 40;
            default: return 100; // unfollow
        }
    }

    // Όριο ανά ώρα (σταθερό)
    static int hourCap(String kind) {
        switch (kind) {
            case "like": return 100;
            case "follow": return 10;
            case "comment": return 6;
            default: return 12; // unfollow
        }
    }

    static int defaultDay(String kind) {
        switch (kind) {
            case "like": return 300;
            case "follow": return 30;
            case "comment": return 15;
            default: return 40;
        }
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("autoscroll", Context.MODE_PRIVATE);
    }

    private static String day() {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
    }

    private static String hour() {
        return new SimpleDateFormat("yyyyMMddHH", Locale.US).format(new Date());
    }

    static int dayCap(Context c, String kind) {
        int v = prefs(c).getInt("cap_" + kind, defaultDay(kind));
        return Math.max(0, Math.min(v, ceilDay(kind)));
    }

    static int doneToday(Context c, String kind) {
        return prefs(c).getInt("cnt_" + kind + "_d_" + day(), 0);
    }

    static int doneThisHour(Context c, String kind) {
        return prefs(c).getInt("cnt_" + kind + "_h_" + hour(), 0);
    }

    static boolean dayAllowed(Context c, String kind) {
        return doneToday(c, kind) < dayCap(c, kind);
    }

    static boolean hourAllowed(Context c, String kind) {
        return doneThisHour(c, kind) < hourCap(kind);
    }

    static void inc(Context c, String kind) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit();
        // καθάρισμα παλιών ημερών
        List<String> old = new ArrayList<>();
        for (Map.Entry<String, ?> en : p.getAll().entrySet()) {
            String k = en.getKey();
            if (k.startsWith("cnt_")) {
                String tail = k.substring(k.lastIndexOf('_') + 1);
                if (!tail.startsWith(day())) old.add(k);
            }
        }
        for (String k : old) e.remove(k);
        String dk = "cnt_" + kind + "_d_" + day();
        String hk = "cnt_" + kind + "_h_" + hour();
        e.putInt(dk, p.getInt(dk, 0) + 1);
        e.putInt(hk, p.getInt(hk, 0) + 1);
        e.apply();
    }

    static int getInt(Context c, String key, int def) {
        return prefs(c).getInt(key, def);
    }

    static String getStr(Context c, String key, String def) {
        return prefs(c).getString(key, def);
    }

    static void saveCrash(Context c, Throwable t) {
        try {
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            String txt = new Date() + "\n" + sw;
            if (txt.length() > 4000) txt = txt.substring(0, 4000);
            prefs(c).edit().putString("last_crash", txt).commit();
        } catch (Throwable ignored) { }
    }

    static String summary(Context c) {
        return "Σήμερα: like " + doneToday(c, "like") + "/" + dayCap(c, "like")
                + " · follow " + doneToday(c, "follow") + "/" + dayCap(c, "follow")
                + " · σχόλια " + doneToday(c, "comment") + "/" + dayCap(c, "comment")
                + " · unfollow " + doneToday(c, "unfollow") + "/" + dayCap(c, "unfollow");
    }
}
