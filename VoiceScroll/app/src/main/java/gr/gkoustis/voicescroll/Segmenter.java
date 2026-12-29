package gr.gkoustis.voicescroll;

import java.util.Arrays;

/**
 * Βρίσκει σύντομες, μεμονωμένες λέξεις που ξεχωρίζουν σε ένταση από ό,τι παίζει γύρω (π.χ. το βίντεο).
 * Κοιτάζει κορυφές έντασης: πριν και μετά από τη λέξη ο ήχος πρέπει να πέφτει αισθητά.
 */
public class Segmenter {
    public static final int RATE = 16000;
    public static final int FRAME = 320;          // 20 ms
    static final int H = 220;                     // 4,4 δευτ. ιστορικό
    static final int END = 13;                    // 260 ms πτώση μετά
    static final int BEFORE = 8;                  // 160 ms πτώση πριν
    static final int MIN = 3, MAX = 60;           // το κοφτό «stop» έχει μόνο 60-80 ms δυνατά

    public volatile float ratio = 1.8f;           // πόσο πιο δυνατά από το περιβάλλον
    /** Πόσο πέφτει ο ήχος γύρω από τη λέξη. */
    public volatile float[] drops = {0.35f};
    public volatile float minLevel = 0.0004f;

    private final float[] rms = new float[H];
    private final float[] ring = new float[FRAME * H];
    private long t = 0;                           // αριθμός καρέ
    private long lastEnd = -1;
    private float lastPeak = 0;
    private float level = 0;

    private float loud = 100f;
    private String why = null;

    /** Γιατί απορρίφθηκε ο τελευταίος δυνατός ήχος (μία φορά ο καθένας), αλλιώς null. */
    public String takeReject() { String w = why; why = null; return w; }


    public float level() { return level; }

    /** Πόσες φορές πιο δυνατή από το περιβάλλον ήταν η τελευταία λέξη. */
    public float loudness() { return loud; }

    private float at(long i) { return i < 0 ? 0f : rms[(int) (i % H)]; }

    /** Δίνεις ακριβώς 320 δείγματα. Επιστρέφει τη λέξη μόλις τελειώσει, αλλιώς null. */
    public float[] push(float[] f) {
        double e = 0;
        int base = (int) (t % H) * FRAME;
        for (int i = 0; i < FRAME; i++) { e += f[i] * f[i]; ring[base + i] = f[i]; }
        level = (float) Math.sqrt(e / FRAME);
        rms[(int) (t % H)] = level;
        long now = t++;
        for (float d : drops) { float[] w = find(now, d); if (w != null) { why = null; return w; } }
        return null;
    }

    private float[] find(long now, float drop) {

        long end = now - END;                     // τελευταίο καρέ της λέξης
        if (end < MIN) return null;
        // κορυφή στα τελευταία MAX καρέ πριν από την πτώση
        long pk = end; float p = 0;
        for (long i = end; i > end - MAX && i > lastEnd && i >= 0; i--) if (at(i) > p) { p = at(i); pk = i; }
        if (p < minLevel) return null;
        float low = p * drop;
        if (at(end) < low) return null;           // η λέξη πρέπει να τελειώνει ακριβώς εδώ
        for (long i = end + 1; i <= now; i++) if (at(i) >= low) return null;
        // αρχή
        long start = pk; int run = 0; long i = pk;
        for (; i >= 0 && pk - i <= MAX + BEFORE; i--) {
            if (at(i) < low) { if (++run >= BEFORE) break; } else { run = 0; start = i; }
        }
        if (run < BEFORE && i >= 0) { why = "συνεχόμενος ήχος, δεν ξεχωρίζει λέξη · ένταση " + p; return null; }
        int len = (int) (end - start + 1);
        if (len < MIN || len > MAX) { why = "διάρκεια " + len * 20 + "ms · ένταση " + p; return null; }
        // περιβάλλον πριν από τη λέξη
        float q = 100f;
        int n = (int) Math.min(100, start);
        if (n > 10) {
            float[] s = new float[n];
            for (int k = 0; k < n; k++) s[k] = at(start - 1 - k);
            Arrays.sort(s);
            float around = s[(int) (n * 0.7f)];
            if (p < ratio * around) { why = "όχι πιο δυνατά από το βίντεο · ένταση " + p + " γύρω " + around; return null; }
            q = p / Math.max(around, 1e-5f);
        }
        // Ουρά/αντίλαλος της προηγούμενης λέξης, όχι νέα λέξη
        if (lastEnd >= 0 && start - lastEnd < 45 && p < 0.4f * lastPeak) return null;
        lastPeak = p;
        loud = q;
        lastEnd = end;
        return cut(Math.max(0, start - (drop > 0.5f ? 14 : 9)), Math.min(now, end + 12));
    }

    private float[] cut(long a, long b) {
        float[] o = new float[(int) (b - a + 1) * FRAME];
        float max = 1e-4f;
        int k = 0;
        for (long i = a; i <= b; i++) {
            int base = (int) (i % H) * FRAME;
            for (int j = 0; j < FRAME; j++) { float v = ring[base + j]; o[k++] = v; max = Math.max(max, Math.abs(v)); }
        }
        float g = Math.min(200f, 0.4f / max);
        for (int j = 0; j < o.length; j++) o[j] *= g;
        return o;
    }
}
