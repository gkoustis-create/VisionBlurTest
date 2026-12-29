package gr.gkoustis.voicescroll;

import java.util.Locale;

/** Αποφασίζει αν μια λέξη είναι εντολή ΚΑΙ αν την είπε ο ιδιοκτήτης. */
final class Judge {
    static final class Verdict {
        Commands.Cmd cmd; boolean accepted; float score, need; String text = "";
        String describe() {
            if (cmd == null) return "";
            return cmd + (accepted ? " ✓" : " ✗ άλλη φωνή") + String.format(Locale.US, " (%d%%)", Math.round(Math.max(0, score) * 100));
        }
    }

    static Verdict judge(Engine e, Store.Voice v, boolean lock, float strict, float[] word, float loudness) {
        Verdict r = new Verdict();
        r.text = Commands.clean(e.hear(word));
        // Πρώτα ό,τι έμαθε από εσένα, μετά ο γενικός κανόνας
        for (Commands.Cmd k : Commands.Cmd.values()) if (!r.text.isEmpty() && !r.text.contains(" ") && v.alias.get(k).contains(r.text)) r.cmd = k;
        if (r.cmd == null) r.cmd = Commands.match(r.text);
        // Ξένη λέξη: σβήνεται αμέσως, δεν γράφεται και δεν δείχνεται πουθενά
        if (r.cmd == null) { r.text = ""; return r; }
        r.score = Engine.best(e.print(word), v.prints.get(r.cmd));
        r.need = strict;
        r.accepted = !lock || v.prints.get(r.cmd).isEmpty() || r.score >= r.need;
        return r;
    }
}
