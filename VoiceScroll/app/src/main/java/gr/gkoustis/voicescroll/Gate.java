package gr.gkoustis.voicescroll;

/**
 * Μία λέξη, μία εντολή. Η ίδια λέξη ακούγεται σε πολλά διαδοχικά κομμάτια, και κομμένη μοιάζει με άλλη
 * (το «back» με «like», το «next» με «back»). Οι χρόνοι είναι σε ms.
 */
public final class Gate {
    private Commands.Cmd last;
    private long lastAt = -100000, backAt = -100000;

    /** Κομμάτι 1,5 δευτ. που μόλις τελείωσε. Το «back» θέλει δύο συνεχόμενα, για να έχει ακουστεί ολόκληρο. */
    public synchronized boolean window(Commands.Cmd c, long now) {
        if (c == Commands.Cmd.BACK) {
            boolean twice = now - backAt < 900;
            backAt = now;
            if (!twice) return false;
        }
        if (c != last && now - lastAt < 1800) return false; // έχει μέσα του ακόμα την προηγούμενη λέξη
        return pass(c, now);
    }

    /** Ολόκληρη λέξη με διάρκεια ms, που μόλις τελείωσε. */
    public synchronized boolean word(Commands.Cmd c, long ms, long now) {
        if (c != last && now - ms - 300 < lastAt) return false; // άρχισε πριν από την προηγούμενη εντολή: είναι η ίδια λέξη
        return pass(c, now);
    }

    public synchronized boolean recent(Commands.Cmd c, long now) { return c == last && now - lastAt < 2200; }

    private boolean pass(Commands.Cmd c, long now) {
        if (recent(c, now)) return false;
        last = c; lastAt = now;
        return true;
    }
}
