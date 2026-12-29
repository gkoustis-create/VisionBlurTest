package gr.gkoustis.voicescroll;

import java.util.ArrayList;
import java.util.List;

/**
 * Συγχρονίζει τον ήχο που παίζει το κινητό με αυτόν που ακούει το μικρόφωνο (έρχονται με άγνωστη
 * καθυστέρηση) και αφαιρεί τον πρώτο από τον δεύτερο. Καθαρή Java, ώστε να δοκιμάζεται και εκτός κινητού.
 */
public final class Separator {
    private static final int N = EchoCanceller.N, RING = 1 << 17;   // 8 δευτ.
    private static final int LEAD = 96;                              // 6 ms περιθώριο
    private static final int CHUNK = 32768, FFT = 1 << 16, REACH = 16000;
    private static final int MAX_WAIT = 9600;                        // 0,6 δευτ.

    private final float[] mic = new float[RING], left = new float[RING], right = new float[RING];
    private long micN = 0, refN = 0, done = 0, nextSearch = CHUNK;
    private EchoCanceller aec = new EchoCanceller(14, 2);
    private boolean locked = false;
    private long offset = 0, candidate = Long.MIN_VALUE;             // mic[i] <-> ref[i - offset]
    private final float[] out = new float[Segmenter.FRAME];
    private int outN = 0;
    private float refLevel = 0;
    private float lastPeak = 0;

    public Separator() { aec.suppress = 0; }

    public synchronized void ref(float[] l, float[] r, int n) {
        double e = 0;
        for (int i = 0; i < n; i++) {
            int k = (int) ((refN + i) & (RING - 1));
            left[k] = l[i]; right[k] = r[i];
            e += l[i] * l[i] + r[i] * r[i];
        }
        refN += n;
        refLevel = 0.9f * refLevel + 0.1f * (float) Math.sqrt(e / (2 * Math.max(1, n)));
    }

    public synchronized boolean locked() { return locked; }
    public synchronized float refLevel() { return refLevel; }
    public synchronized float reductionDb() { return locked ? aec.reductionDb() : 0; }
    public synchronized long offset() { return offset; }
    public synchronized float peak() { return lastPeak; }
    /** Άλλαξε η ένταση του ηχείου: το φίλτρο ξαναμαθαίνει γρήγορα. */
    public synchronized void levelChanged() { aec.relearn(); }

    /** Ένα καρέ μικροφώνου (320)· επιστρέφει όσα καθαρά καρέ είναι έτοιμα. */
    public synchronized List<float[]> mic(float[] f) {
        for (int i = 0; i < f.length; i++) mic[(int) ((micN + i) & (RING - 1))] = f[i];
        micN += f.length;
        if (micN >= nextSearch) {
            nextSearch = micN + (locked ? 80000 : 16000);
            search();
        }
        List<float[]> ready = new ArrayList<>();
        while (done + N <= micN) {
            long from = done - offset + LEAD;
            if (locked && from + N > refN && micN - done < MAX_WAIT) break; // περίμενε να φτάσει ο ήχος του βίντεο
            float[] m = new float[N];
            float[][] r = new float[2][N];
            for (int i = 0; i < N; i++) {
                m[i] = mic[(int) ((done + i) & (RING - 1))];
                long k = from + i;
                if (locked && k >= 0 && k < refN && k > refN - RING) { r[0][i] = left[(int) (k & (RING - 1))]; r[1][i] = right[(int) (k & (RING - 1))]; }
            }
            done += N;
            float[] e = locked ? aec.process(m, r) : m;
            for (float v : e) {
                out[outN++] = v;
                if (outN == out.length) { ready.add(out.clone()); outN = 0; }
            }
        }
        return ready;
    }

    /** Βρίσκει την καθυστέρηση: πού «κουμπώνει» ο ήχος του βίντεο μέσα στο μικρόφωνο. */
    private void search() {
        long ms = micN - CHUNK;                       // κομμάτι μικροφώνου
        long rs = refN - CHUNK;                       // αντίστοιχο κομμάτι από μέσα
        if (rs < 0 || refLevel < 1e-4f) return;
        float[] ar = new float[FFT], ai = new float[FFT], br = new float[FFT], bi = new float[FFT];
        for (int i = 0; i < CHUNK; i++) {
            ar[i] = mic[(int) ((ms + i) & (RING - 1))];
            int k = (int) ((rs + i) & (RING - 1));
            br[i] = left[k] + right[k];
        }
        fft(ar, ai, false); fft(br, bi, false);
        for (int i = 0; i < FFT; i++) {
            float x = ar[i] * br[i] + ai[i] * bi[i], y = ai[i] * br[i] - ar[i] * bi[i];
            float g = 1f / ((float) Math.sqrt(x * x + y * y) + 1e-9f);
            int bin = Math.min(i, FFT - i);
            if (bin < 1200 || bin > 24000) g = 0;     // 300 Hz - 6 kHz
            ar[i] = x * g; ai[i] = y * g;
        }
        fft(ar, ai, true);
        float best = 0; int at = 0; double sum = 0;
        for (int d = -REACH; d <= REACH; d++) {
            float v = Math.abs(ar[(d + FFT) % FFT]);
            sum += v * v;
            if (v > best) { best = v; at = d; }
        }
        lastPeak = best / (float) Math.sqrt(sum / (2 * REACH + 1));
        if (lastPeak < 7) return; // ο θόρυβος δίνει 4-6
        long off = (ms + at) - rs;
        if (locked && Math.abs(off - offset) < 64) { candidate = Long.MIN_VALUE; return; }
        // Θέλει δύο φορές το ίδιο αποτέλεσμα πριν το εμπιστευτεί
        if (Math.abs(off - candidate) < 24) {
            offset = off; locked = true; candidate = Long.MIN_VALUE;
            aec = new EchoCanceller(14, 2); aec.suppress = 0;
        } else { candidate = off; nextSearch = micN + 8000; }
    }

    private static void fft(float[] r, float[] m, boolean inv) {
        int n = r.length, bits = Integer.numberOfTrailingZeros(n);
        for (int i = 0; i < n; i++) { int j = Integer.reverse(i) >>> (32 - bits); if (j > i) { float t = r[i]; r[i] = r[j]; r[j] = t; t = m[i]; m[i] = m[j]; m[j] = t; } }
        for (int len = 2; len <= n; len <<= 1) {
            int half = len / 2;
            double a = (inv ? 2 : -2) * Math.PI / len, wr = Math.cos(a), wi = Math.sin(a);
            for (int i = 0; i < n; i += len) {
                double c = 1, s = 0;
                for (int j = 0; j < half; j++) {
                    int u = i + j, v = u + half;
                    float tr = (float) (r[v] * c - m[v] * s), ti = (float) (r[v] * s + m[v] * c);
                    r[v] = r[u] - tr; m[v] = m[u] - ti; r[u] += tr; m[u] += ti;
                    double t = c * wr - s * wi; s = c * wi + s * wr; c = t;
                }
            }
        }
        if (inv) for (int i = 0; i < n; i++) { r[i] /= n; m[i] /= n; }
    }
}
