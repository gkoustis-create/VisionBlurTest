package gr.gkoustis.voicescroll;

import java.util.Locale;
import java.util.regex.Pattern;

/** Οι ΤΡΕΙΣ μόνο εντολές της εφαρμογής. Ό,τι άλλο ακουστεί, αγνοείται. */
public final class Commands {
    public enum Cmd { SCROLL, STOP, LIKE }

    /** Μικρές λέξεις που «ακούει» η μηχανή μπροστά από την εντολή όταν παίζει ήχος από πίσω. */
    private static final String PRE = "((IT|ITS|I|HE|HES|SO|THAT|THATS|THUS|LETS|WHATS|TO) )?";
    private static final Pattern SCROLL = Pattern.compile(
            PRE + "(SCR\\w+|SCAR\\w+|SCUR\\w+|SCORR\\w+|SCHOOL|SKIR\\w+|STROLL|GROLL|SPRAWL|CRUEL|GIRL)( ALL| UP)?");
    private static final Pattern STOP = Pattern.compile(PRE + "(STOP\\w*|STEP|STUFF|SOP|STUB|STAPH?)");
    private static final Pattern LIKE = Pattern.compile(PRE + "(LIKE[SD]?|LIGHT|LAKE|BLAKE|FLAKE|LIFE|LICK|LYKE)");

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

    public static Cmd match(String heard) {
        String s = clean(heard);
        if (SCROLL.matcher(s).matches()) return Cmd.SCROLL;
        if (STOP.matcher(s).matches()) return Cmd.STOP;
        if (LIKE.matcher(s).matches()) return Cmd.LIKE;
        return null;
    }
}
