package gr.gkoustis.voicescroll;

import java.util.Locale;
import java.util.regex.Pattern;

/** Οι ΤΡΕΙΣ μόνο κινήσεις της εφαρμογής. Ό,τι άλλο ακουστεί, αγνοείται. */
public final class Commands {
    public enum Cmd { NEXT, MOVE, STOP, LIKE;
        /** Το «next» και το «move» κάνουν την ίδια κίνηση. */
        public Cmd action() { return this == MOVE ? NEXT : this; }
    }

    // Πώς γράφει η μηχανή την κάθε λέξη, ανάλογα με την προφορά
    private static final Pattern NEXT = Pattern.compile("NEXT\\w*|NECKS?|NEST|NETS?|EXIT|TEXTS?|CONNECTS?");
    private static final Pattern MOVE = Pattern.compile("MOVE[SD]?|MOVIES?|MOVING|MOO|REMOVE|GROOVE");
    private static final Pattern STOP = Pattern.compile("STOP\\w*|STEP|STUFF|SOP|STUB|STAPH?|STOUT");
    private static final Pattern LIKE = Pattern.compile("LIKE[SD]?|LIGHT|LAKE|BLAKE|FLAKE|LIFE|LICK|LYKE|ALIKE");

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
        if (MOVE.matcher(w).matches()) return Cmd.MOVE;
        if (STOP.matcher(w).matches()) return Cmd.STOP;
        if (LIKE.matcher(w).matches()) return Cmd.LIKE;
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
     * αλλά «stop» και «like» ΔΥΟ φορές, γιατί μόνα τους τα λένε συχνά και τα βίντεο.
     */
    public static Cmd inNoise(String heard) {
        int n = 0, s = 0, l = 0, near = 0, moves = 0;
        for (String x : clean(heard).split(" ")) {
            if (x.equals("NEXT")) n++;
            else if (x.equals("MOVE") && ++moves == 2) n++; // κι αυτό το λένε συχνά τα βίντεο
            else if (x.startsWith("STOP")) s++;
            else if (x.equals("LIKE") || x.equals("LIKED")) l++;
            else if (x.matches("LIGHTS?|LIE|LIFE|LAKE|LINE|LIKELY|BLAKE|SLIGHT|FLIGHT|ALIKE")) near++;
        }
        if (l == 1 && near > 0) l = 2; // το δεύτερο «like» παραμορφωμένο από τον ήχο
        int kinds = (n > 0 ? 1 : 0) + (s > 1 ? 1 : 0) + (l > 1 ? 1 : 0);
        if (kinds != 1) return null;
        return n > 0 ? Cmd.NEXT : s > 1 ? Cmd.STOP : Cmd.LIKE;
    }
}
