package gr.gkoustis.voicescroll;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Ρυθμίσεις και το «αποτύπωμα» της φωνής. Όλα μένουν μέσα στο κινητό. */
final class Store {
    private Store() { }
    static SharedPreferences p(Context c) { return c.getSharedPreferences("voicescroll", Context.MODE_PRIVATE); }

    static int seconds(Context c) { return p(c).getInt("seconds", 6); }
    static boolean lock(Context c) { return p(c).getBoolean("lock", true); }
    static float strict(Context c) { return p(c).getInt("strict3", 20) / 100f; }
    /** Ποια είσοδος μικροφώνου σε πιάνει καλύτερα· τη βρίσκει η εκμάθηση. */
    static int source(Context c) { return p(c).getInt("source", 0); }
    static boolean echo(Context c) { return p(c).getBoolean("echo2", false); }
    static boolean separate(Context c) { return android.os.Build.VERSION.SDK_INT >= 29 && p(c).getBoolean("separate", true); }
    static boolean duck(Context c) { return p(c).getBoolean("cap2", false); }
    static boolean enrolled(Context c) { return p(c).getBoolean("enrolled3", false); }

    static class Voice {
        final Map<Commands.Cmd, List<float[]>> prints = new HashMap<>();
        final Map<Commands.Cmd, Set<String>> alias = new HashMap<>();
        Voice() {
            for (Commands.Cmd k : Commands.Cmd.values()) {
                prints.put(k, new ArrayList<>());
                alias.put(k, new LinkedHashSet<>());
            }
        }
    }

    static void saveVoice(Context c, Voice v) {
        SharedPreferences.Editor e = p(c).edit();
        for (Commands.Cmd k : Commands.Cmd.values()) {
            StringBuilder b = new StringBuilder();
            for (float[] f : v.prints.get(k)) {
                if (b.length() > 0) b.append('|');
                for (int i = 0; i < f.length; i++) { if (i > 0) b.append(','); b.append(f[i]); }
            }
            e.putString("print_" + k, b.toString());
            e.putString("alias_" + k, String.join("|", v.alias.get(k)));
        }
        e.putBoolean("enrolled3", true).apply();
    }

    static Voice loadVoice(Context c) {
        Voice v = new Voice();
        for (Commands.Cmd k : Commands.Cmd.values()) {
            for (String s : p(c).getString("print_" + k, "").split("\\|")) {
                if (s.isEmpty()) continue;
                String[] q = s.split(",");
                float[] f = new float[q.length];
                for (int i = 0; i < f.length; i++) f[i] = Float.parseFloat(q[i]);
                v.prints.get(k).add(f);
            }
            for (String s : p(c).getString("alias_" + k, "").split("\\|")) if (!s.isEmpty()) v.alias.get(k).add(s);
        }
        return v;
    }
}
