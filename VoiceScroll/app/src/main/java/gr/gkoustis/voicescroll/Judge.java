package gr.gkoustis.voicescroll;

/** Αποφασίζει αν μια λέξη είναι εντολή ΚΑΙ αν την είπε ο ιδιοκτήτης. */
final class Judge {
    static final class Verdict {
        Commands.Cmd cmd; boolean accepted; float score, need; String text = "";
    }

    static Verdict judge(Engine e, Store.Voice v, boolean lock, float strict, float[] word, float loudness) {
        Verdict r = new Verdict();
        r.text = Commands.clean(e.hear(word));
        // Πρώτα ο γενικός κανόνας, μετά ό,τι ιδιαίτερο έμαθε από εσένα
        r.cmd = Commands.match(r.text);
        if (r.cmd == null && !r.text.isEmpty() && !r.text.contains(" "))
            for (Commands.Cmd k : Commands.Cmd.values()) if (v.alias.get(k).contains(r.text)) r.cmd = k;
        // Ξένη λέξη: σβήνεται αμέσως, δεν γράφεται και δεν δείχνεται πουθενά
        if (r.cmd == null) { r.text = ""; return r; }
        r.score = Engine.best(e.print(word), v.prints.get(r.cmd));
        r.need = strict;
        r.accepted = !lock || v.prints.get(r.cmd).isEmpty() || r.score >= r.need;
        return r;
    }
}
