package gr.gkoustis.voicescroll;

/**
 * Διαχωρισμός: αφαιρεί από το μικρόφωνο τον ήχο που παίζει το ίδιο το κινητό.
 * Μαθαίνει συνεχώς πώς αλλάζει ο ήχος από το ηχείο ως το μικρόφωνο (φίλτρο Kalman στο πεδίο συχνοτήτων)
 * και στο τέλος σβήνει ό,τι υπόλειμμα μοιάζει με το βίντεο.
 */
public final class EchoCanceller {
    public static final int N = 256;                 // 16 ms στα 16 kHz
    private static final int F = 2 * N, B = N + 1;
    private final int parts, ch, total;
    private final float[][] xr, xi, wr, wi, p;       // [κομμάτι][συχνότητα]
    private final float[][] xPrev;
    private final float[] ps = new float[B], pe = new float[B], py = new float[B];
    private int head = 0, turn = 0;
    private final float[] re = new float[F], im = new float[F];
    private final float[] prevE = new float[N], ola = new float[N], win = new float[F];
    private final float[] yr = new float[B], yi = new float[B], er = new float[B], ei = new float[B], den = new float[B];
    private static final float A = 0.9998f;
    /** 0 = καθόλου σβήσιμο υπολείμματος. */
    public float suppress = 1.0f, floor = 0.06f;
    private float sm = 1e-9f, se = 1e-9f;

    public EchoCanceller(int parts, int channels) {
        this.parts = parts; ch = channels; total = parts * ch;
        xr = new float[total][B]; xi = new float[total][B]; wr = new float[total][B]; wi = new float[total][B]; p = new float[total][B];
        for (float[] q : p) java.util.Arrays.fill(q, 1f);
        java.util.Arrays.fill(ps, 1e-4f);
        xPrev = new float[ch][N];
        for (int i = 0; i < F; i++) win[i] = (float) Math.sin(Math.PI * (i + 0.5) / F);
    }

    /** Κρατάει ό,τι έμαθε αλλά προσαρμόζεται πάλι γρήγορα. */
    public void relearn() { for (float[] q : p) for (int k = 0; k < B; k++) q[k] = Math.max(q[k], 0.02f); }

    /** Πόσο μειώθηκε η ένταση, σε dB. */
    public float reductionDb() { return (float) (10 * Math.log10(sm / Math.max(se, 1e-12f))); }

    /** mic: N δείγματα· ref[κανάλι]: N δείγματα του ήχου που παίζει. Επιστρέφει N καθαρισμένα δείγματα. */
    public float[] process(float[] mic, float[][] ref) {
        head = (head + parts - 1) % parts;
        for (int c = 0; c < ch; c++) {
            System.arraycopy(xPrev[c], 0, re, 0, N);
            System.arraycopy(ref[c], 0, re, N, N);
            System.arraycopy(ref[c], 0, xPrev[c], 0, N);
            java.util.Arrays.fill(im, 0);
            fft(re, im, false);
            int s = c * parts + head;
            System.arraycopy(re, 0, xr[s], 0, B); System.arraycopy(im, 0, xi[s], 0, B);
        }
        java.util.Arrays.fill(yr, 0); java.util.Arrays.fill(yi, 0);
        for (int q = 0; q < total; q++) {
            float[] ar = xr[slot(q)], ai = xi[slot(q)], br = wr[q], bi = wi[q];
            for (int k = 0; k < B; k++) { yr[k] += ar[k] * br[k] - ai[k] * bi[k]; yi[k] += ar[k] * bi[k] + ai[k] * br[k]; }
        }
        unpack(yr, yi); fft(re, im, true);
        float[] e = new float[N], y = new float[N];
        float a = 0, b = 0;
        for (int i = 0; i < N; i++) { y[i] = re[N + i]; e[i] = mic[i] - y[i]; a += mic[i] * mic[i]; b += e[i] * e[i]; }
        if (b > 4 * a) { // ξέφυγε: ξεκινάει από την αρχή αυτό το κομμάτι
            for (int q = 0; q < total; q++) { for (int k = 0; k < B; k++) { wr[q][k] *= 0.5f; wi[q][k] *= 0.5f; p[q][k] = 1f; } }
            System.arraycopy(mic, 0, e, 0, N);
        }
        sm = 0.98f * sm + 0.02f * a; se = 0.98f * se + 0.02f * Math.min(b, a);

        java.util.Arrays.fill(re, 0); java.util.Arrays.fill(im, 0);
        System.arraycopy(e, 0, re, N, N);
        fft(re, im, false);
        System.arraycopy(re, 0, er, 0, B); System.arraycopy(im, 0, ei, 0, B);
        java.util.Arrays.fill(den, 0);
        for (int q = 0; q < total; q++) {
            float[] ar = xr[slot(q)], ai = xi[slot(q)], pp = p[q];
            for (int k = 0; k < B; k++) den[k] += (ar[k] * ar[k] + ai[k] * ai[k]) * pp[k];
        }
        for (int k = 0; k < B; k++) {
            float e2 = er[k] * er[k] + ei[k] * ei[k];
            ps[k] = 0.9f * ps[k] + 0.1f * e2;
            den[k] = 0.5f * den[k] + Math.max(ps[k], e2 * 0.5f) + 1e-6f;
        }
        for (int q = 0; q < total; q++) {
            float[] ar = xr[slot(q)], ai = xi[slot(q)], pp = p[q], br = wr[q], bi = wi[q];
            float[] gr = tmpR, gi = tmpI;
            for (int k = 0; k < B; k++) {
                float g = 0.5f * pp[k] / den[k];
                gr[k] = g * (ar[k] * er[k] + ai[k] * ei[k]);
                gi[k] = g * (ar[k] * ei[k] - ai[k] * er[k]);
                float w2 = br[k] * br[k] + bi[k] * bi[k];
                pp[k] = Math.max(1e-7f, A * A * (1 - 0.5f * g * (ar[k] * ar[k] + ai[k] * ai[k])) * pp[k] + (1 - A * A) * w2);
            }
            unpack(gr, gi); fft(re, im, true);
            for (int i = N; i < F; i++) re[i] = 0;
            java.util.Arrays.fill(im, 0);
            fft(re, im, false);
            for (int k = 0; k < B; k++) { br[k] += re[k]; bi[k] += im[k]; }
        }
        if (suppress <= 0) return e;

        // υπόλειμμα: όπου ό,τι έμεινε είναι μικρό μπροστά στον ήχο που αφαιρέθηκε, χαμηλώνει
        float[] yy = y2; // προηγούμενο + τωρινό y
        for (int i = 0; i < N; i++) { re[i] = yy[i] * win[i]; re[N + i] = y[i] * win[N + i]; }
        System.arraycopy(y, 0, yy, 0, N);
        java.util.Arrays.fill(im, 0); fft(re, im, false);
        for (int k = 0; k < B; k++) py[k] = 0.5f * py[k] + 0.5f * (re[k] * re[k] + im[k] * im[k]);
        for (int i = 0; i < N; i++) { re[i] = prevE[i] * win[i]; re[N + i] = e[i] * win[N + i]; }
        System.arraycopy(e, 0, prevE, 0, N);
        java.util.Arrays.fill(im, 0); fft(re, im, false);
        for (int k = 0; k < B; k++) {
            float e2 = re[k] * re[k] + im[k] * im[k];
            pe[k] = 0.5f * pe[k] + 0.5f * e2;
            float g = Math.max(floor, 1 - suppress * leak * py[k] / (pe[k] + 1e-9f));
            re[k] *= g; im[k] *= g;
            if (k > 0 && k < N) { re[F - k] = re[k]; im[F - k] = -im[k]; }
        }
        fft(re, im, true);
        float[] out = new float[N];
        for (int i = 0; i < N; i++) { out[i] = ola[i] + re[i] * win[i]; ola[i] = re[N + i] * win[N + i]; }
        return out;
    }

    public float leak = 0.1f;
    private final float[] y2 = new float[N], tmpR = new float[B], tmpI = new float[B];

    private int slot(int q) { return (q / parts) * parts + (head + q % parts) % parts; }

    private void unpack(float[] a, float[] b) {
        for (int k = 0; k < B; k++) { re[k] = a[k]; im[k] = b[k]; }
        for (int k = 1; k < N; k++) { re[F - k] = a[k]; im[F - k] = -b[k]; }
        im[0] = 0; im[N] = 0;
    }

    // --- FFT 512
    private static final float[] COS = new float[F / 2], SIN = new float[F / 2];
    private static final int[] REV = new int[F];
    static {
        for (int i = 0; i < F / 2; i++) { COS[i] = (float) Math.cos(2 * Math.PI * i / F); SIN[i] = (float) Math.sin(2 * Math.PI * i / F); }
        int bits = Integer.numberOfTrailingZeros(F);
        for (int i = 0; i < F; i++) REV[i] = Integer.reverse(i) >>> (32 - bits);
    }
    static void fft(float[] r, float[] m, boolean inv) {
        for (int i = 0; i < F; i++) { int j = REV[i]; if (j > i) { float t = r[i]; r[i] = r[j]; r[j] = t; t = m[i]; m[i] = m[j]; m[j] = t; } }
        for (int len = 2; len <= F; len <<= 1) {
            int half = len / 2, st = F / len;
            for (int i = 0; i < F; i += len) for (int j = 0; j < half; j++) {
                float c = COS[j * st], s = inv ? SIN[j * st] : -SIN[j * st];
                int u = i + j, v = u + half;
                float tr = r[v] * c - m[v] * s, ti = r[v] * s + m[v] * c;
                r[v] = r[u] - tr; m[v] = m[u] - ti; r[u] += tr; m[u] += ti;
            }
        }
        if (inv) for (int i = 0; i < F; i++) { r[i] /= F; m[i] /= F; }
    }
}
