package gr.gkoustis.voicescroll;

import java.util.Locale;
import java.util.regex.Pattern;

/** Οι ΤΕΣΣΕΡΙΣ μόνο κινήσεις της εφαρμογής. Ό,τι άλλο ακουστεί, αγνοείται. */
public final class Commands {
    public enum Cmd { NEXT, STOP, LIKE, BACK }

    // Πώς γράφει η μηχανή την κάθε λέξη, ανάλογα με την προφορά
    private static final Pattern NEXT = Pattern.compile("NEXT\\w*|NECKS?|NEST|NETS?|EXIT|TEXTS?|CONNECTS?");
    private static final Pattern STOP = Pattern.compile("STOP\\w*|STEP|STUFF|SOP|STUB|STAPH?|STOUT");
    private static final Pattern LIKE = Pattern.compile("LIKE[SD]?|LIGHT|LAKE|BLAKE|FLAKE|LIFE|LICK|LYKE|ALIKE|BIKE|MIKE|HIKE|PIKE");
    private static final Pattern BACK = Pattern.compile("BACKS?|BUCKS?|BACH|PACK|BAG");

    private Commands() { }

    public static String clean(String heard) {
        if (heard == null) return "";
        String s = heard.toUpperCase(Locale.ROOT).replace("'", "").trim().replaceAll("\\s+", " "), p;
        do {
            p = s;
            s = s.replaceAll("^(AND|A|THE|UM|OH|UH) ", "").replaceAll(" (AND|A|THE|UM|UH|WITH|WAS|FOR)$", "");
        } while (!p.equals(s));
        return s;
    }

    private static Cmd one(String w) {
        if (NEXT.matcher(w).matches()) return Cmd.NEXT;
        if (STOP.matcher(w).matches()) return Cmd.STOP;
        if (LIKE.matcher(w).matches()) return Cmd.LIKE;
        if (BACK.matcher(w).matches()) return Cmd.BACK;
        return null;
    }

    /** Η εντολή μπορεί να έχει γύρω της 1-2 μικρές λέξεις (ανάσα, αντίλαλος), όχι ολόκληρη φράση. */
    public static Cmd match(String heard) {
        String all = clean(heard);
        // Μόνο όταν είναι ΟΛΟ αυτό που ακούστηκε (χάθηκε το τελικό «π»)
        if (all.matches("SO|SUPP?|SUPPLY")) return Cmd.STOP;
        String[] w = all.split(" ");
        if (w.length > 3) return null;
        Cmd found = null;
        for (String x : w) {
            Cmd c = one(x);
            if (c != null) { if (found != null && found != c) return null; found = c; }
            else if (x.length() > 5) return null;
        }
        return found;
    }

    /** Μέσα σε συνεχή ήχο το «back» θέλει καθαρή γραφή. */
    public static boolean clearBack(String heard) { return (" " + clean(heard) + " ").matches(".* (BACK|BUCK) .*"); }

    /** Η μοναδική εντολή που υπάρχει κάπου μέσα στο κείμενο, αλλιώς null. */
    public static Cmd anywhere(String heard) {
        Cmd found = null;
        for (String x : clean(heard).split(" ")) {
            Cmd c = one(x);
            if (c == null) continue;
            if (found != null && found != c) return null;
            found = c;
        }
        return found;
    }

    /**
     * Μέσα σε ήχο βίντεο, όπου η λέξη δεν ακούγεται μόνη της. Εδώ θέλει «next» μία φορά,
     * αλλά «stop», «like» και «back» ΔΥΟ φορές, γιατί μόνα τους τα λένε συχνά και τα βίντεο.
     */
    public static Cmd inNoise(String heard) {
        int n = 0, s = 0, l = 0, near = 0, b = 0;
        for (String x : clean(heard).split(" ")) {
            if (x.equals("NEXT")) n++;
            else if (x.startsWith("STOP")) s++;
            else if (x.equals("BACK") || x.equals("BUCK")) b++;
            else if (x.equals("LIKE") || x.equals("LIKED")) l++;
            else if (x.matches("LIGHTS?|LIE|LIFE|LAKE|LINE|LIKELY|BLAKE|SLIGHT|FLIGHT|ALIKE")) near++;
        }
        if (l == 1 && near > 0) l = 2; // το δεύτερο «like» παραμορφωμένο από τον ήχο
        int kinds = (n > 0 ? 1 : 0) + (s > 1 ? 1 : 0) + (l > 1 ? 1 : 0) + (b > 1 ? 1 : 0);
        if (kinds != 1) return null;
        return n > 0 ? Cmd.NEXT : s > 1 ? Cmd.STOP : b > 1 ? Cmd.BACK : Cmd.LIKE;
    }
}
