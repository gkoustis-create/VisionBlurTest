package gr.gkoustis.voicescroll;

import java.util.Locale;
import java.util.regex.Pattern;

/** Οι ΤΡΕΙΣ μόνο εντολές της εφαρμογής. Ό,τι άλλο ακουστεί, αγνοείται. */
public final class Commands {
    public enum Cmd { SCROLL, STOP, LIKE }

    // Πώς γράφει η μηχανή την κάθε λέξη, ανάλογα με την προφορά
    private static final Pattern SCROLL = Pattern.compile(
            "SCR\\w+|SCAR\\w+|SCUR\\w+|SCORR\\w+|SCHOOL|SKIR\\w+|SKULL|STROLL|SPRAWL|GROLL|GROW(L|N|LED|LS|ING)?|CRAWL(ED)?|CORAL|CORRAL|CRUEL|GIRL|GRAWL|KROLL|ROLL(ED)?");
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
        if (SCROLL.matcher(w).matches()) return Cmd.SCROLL;
        if (STOP.matcher(w).matches()) return Cmd.STOP;
        if (LIKE.matcher(w).matches()) return Cmd.LIKE;
        return null;
    }

    /** Η εντολή μπορεί να έχει γύρω της 1-2 μικρές λέξεις (ανάσα, αντίλαλος), όχι ολόκληρη φράση. */
    public static Cmd match(String heard) {
        String all = clean(heard);
        // Μόνο όταν είναι ΟΛΟ αυτό που ακούστηκε (χάθηκε το τελικό «π» ή το αρχικό «σκ»)
        if (all.matches("SO|SUPP?|SUPPLY")) return Cmd.STOP;
        if (all.matches("TRUE|THROW|GROWTH|(ITS|LETS) (GO|GOING|THROW)( ON)?|WHICH [CGK]\\w+( \\w+)?")) return Cmd.SCROLL;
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
}
