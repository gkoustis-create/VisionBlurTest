package gr.gkoustis.voicescroll;

import android.content.Context;
import android.content.res.AssetManager;

import com.k2fsa.sherpa.onnx.*;

/** Η αναγνώριση: ήχος λέξης -> κείμενο, και ήχος λέξης -> αποτύπωμα φωνής. Χωρίς ίντερνετ. */
final class Engine {
    /** Πόσο «περιμένει» η μηχανή να ακούσει τις τέσσερις λέξεις. */
    private static final float HOT = 6f;
    private static Engine instance;
    private final OnlineRecognizer asr;
    private final SpeakerEmbeddingExtractor spk;

    static synchronized Engine get(Context c) {
        if (instance == null) instance = new Engine(c.getApplicationContext().getAssets());
        return instance;
    }

    private Engine(AssetManager am) {
        OnlineTransducerModelConfig t = new OnlineTransducerModelConfig();
        t.setEncoder("encoder.onnx");
        t.setDecoder("decoder.onnx");
        t.setJoiner("joiner.onnx");
        OnlineModelConfig m = new OnlineModelConfig();
        m.setTransducer(t);
        m.setTokens("tokens.txt");
        m.setNumThreads(2);
        m.setModelingUnit("bpe");
        m.setBpeVocab("bpe.vocab");
        OnlineRecognizerConfig cfg = new OnlineRecognizerConfig();
        cfg.setModelConfig(m);
        cfg.setDecodingMethod("modified_beam_search");
        cfg.setEnableEndpoint(false);
        cfg.setHotwordsScore(HOT);
        asr = new OnlineRecognizer(am, cfg);
        spk = new SpeakerEmbeddingExtractor(am, new SpeakerEmbeddingExtractorConfig("speaker.onnx", 2, false, "cpu"));
    }

    synchronized String hear(float[] w) {
        float[] x = new float[4800 + w.length + 9600];
        System.arraycopy(w, 0, x, 4800, w.length);
        OnlineStream s = asr.createStream("NEXT/STOP/LIKE/BACK");
        try {
            s.acceptWaveform(x, Segmenter.RATE);
            while (asr.isReady(s)) asr.decode(s);
            return asr.getResult(s).getText();
        } finally { s.release(); }
    }

    /** Κομμάτι συνεχόμενου ήχου: το φέρνει πρώτα στην ίδια ένταση και μετά το ακούει. */
    String hearWindow(float[] w) {
        float max = 1e-4f;
        for (float v : w) max = Math.max(max, Math.abs(v));
        float g = Math.min(200f, 0.4f / max);
        float[] x = new float[w.length];
        for (int i = 0; i < w.length; i++) x[i] = w[i] * g;
        return hear(x);
    }

    /** Αποτύπωμα από το πιο δυνατό σημείο ενός κομματιού συνεχόμενου ήχου. */
    float[] printLoudest(float[] w) {
        int f = Segmenter.FRAME, pk = 0;
        double best = -1;
        for (int i = 0; i + f <= w.length; i += f) {
            double e = 0;
            for (int j = 0; j < f; j++) e += w[i + j] * w[i + j];
            if (e > best) { best = e; pk = i; }
        }
        return print(java.util.Arrays.copyOfRange(w, Math.max(0, pk - 7200), Math.min(w.length, pk + 7200)));
    }

    /** Ομοιότητα με τη φωνή σου: στο πιο δυνατό σημείο και, αν δεν φτάνει, και σε άλλα, γιατί το πιο δυνατό μπορεί να είναι το βίντεο. */
    float likeness(float[] w, java.util.List<float[]> known, float need) {
        float b = best(printLoudest(w), known);
        for (int c = 6400; b < need && c + 6400 <= w.length; c += 5600)
            b = Math.max(b, best(print(java.util.Arrays.copyOfRange(w, c - 6400, c + 6400)), known));
        return b;
    }

    synchronized float[] print(float[] w) {
        int times = w.length < Segmenter.RATE ? 3 : 1;
        float[] x = new float[w.length * times];
        for (int i = 0; i < times; i++) System.arraycopy(w, 0, x, i * w.length, w.length);
        OnlineStream s = spk.createStream();
        try {
            s.acceptWaveform(x, Segmenter.RATE);
            s.inputFinished();
            float[] e = spk.compute(s);
            double n = 0;
            for (float v : e) n += v * v;
            n = Math.sqrt(n) + 1e-9;
            for (int i = 0; i < e.length; i++) e[i] /= n;
            return e;
        } finally { s.release(); }
    }

    static float best(float[] e, java.util.List<float[]> known) {
        float b = -1;
        for (float[] k : known) {
            if (k.length != e.length) continue;
            float d = 0;
            for (int i = 0; i < e.length; i++) d += e[i] * k[i];
            b = Math.max(b, d);
        }
        return b;
    }
}
