package gr.gkoustis.voicescroll;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;

/** Μικρόφωνο με ακύρωση ηχούς, που δίνει μία-μία τις μεμονωμένες λέξεις. */
final class Mic {
    interface Listener {
        void onWord(float[] word, float loudness);
        /** Τα τελευταία 1,5 δευτ. ήχου, κάθε μισό δευτερόλεπτο. */
        default void onWindow(float[] window) { }
        void onLevel(float level);
        void onError(String msg);
    }

    // Οι είσοδοι μικροφώνου έχουν διαφορετική ευαισθησία σε κάθε κινητό
    private static final int[] SOURCES = {MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.CAMCORDER, MediaRecorder.AudioSource.MIC};
    /** Αν υπάρχει, αφαιρεί τον ήχο του κινητού πριν από την αναγνώριση. */
    volatile Separator separator;
    private volatile int src;
    int source() { return src; }
    /** Δοκιμάζει την επόμενη είσοδο χωρίς να σταματήσει. */
    void nextSource() { src = (src + 1) % SOURCES.length; }

    /** Η αναγνώριση τρέχει χωριστά, ώστε να μη χάνεται ήχος από το μικρόφωνο και χαλάει ο συγχρονισμός. */
    private volatile java.util.concurrent.ThreadPoolExecutor brain;
    private final java.util.concurrent.atomic.AtomicInteger skipped = new java.util.concurrent.atomic.AtomicInteger();
    private void think(Runnable r) { try { brain.execute(r); } catch (java.util.concurrent.RejectedExecutionException ignored) { } }

    private volatile boolean on;
    private Thread thread;

    @SuppressLint("MissingPermission")
    void start(final Context c, final boolean echo, final Listener l) {
        if (on) return;
        on = true;
        src = Store.source(c) % SOURCES.length;
        brain = new java.util.concurrent.ThreadPoolExecutor(1, 1, 1, java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.ArrayBlockingQueue<>(3), (r, ex) -> {
                    if (ex.isShutdown()) return;
                    ex.getQueue().poll(); // το πιο παλιό δεν ενδιαφέρει πια
                    skipped.incrementAndGet();
                    ex.execute(r);
                });
        thread = new Thread(() -> {
            // Η αφαίρεση ήχου χαμηλώνει και αλλοιώνει τη φωνή, οπότε μπαίνει μόνο όσο το ηχείο παίζει βίντεο
            boolean stuck = false;
            while (on) {
                boolean use = stuck ? !echo : echo && speakerPlays(c);
                int r = run(c, use, echo, stuck, l);
                if (r == STOP) break;
                if (r == SILENT) stuck = !stuck;
            }
            on = false;
        }, "mic");
        thread.start();
    }

    private static final int WIN = 24000;
    private static final int STOP = 0, SWITCH = 1, SILENT = 2;

    static boolean speakerPlays(Context c) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) != 0 && !earphone(c);
    }

    static boolean earphone(Context c) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        // Ένα ρολόι ή ακουστικό μπορεί να είναι συνδεδεμένο χωρίς να παίζει εκεί ο ήχος: μετράει πού παίζει τώρα
        try {
            android.media.MediaRouter.RouteInfo r = ((android.media.MediaRouter) c.getApplicationContext().getSystemService(Context.MEDIA_ROUTER_SERVICE))
                    .getSelectedRoute(android.media.MediaRouter.ROUTE_TYPE_LIVE_AUDIO);
            if (r != null && r.getDeviceType() == android.media.MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH) return true;
        } catch (Throwable ignored) { }
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_USB_HEADSET) return true;
        }
        return false;
    }

    /** Τρέχει με μία πηγή μέχρι να σταματήσει, να χρειαστεί άλλη πηγή ή να δώσει απόλυτη σιωπή. */
    @SuppressLint("MissingPermission")
    private int run(Context c, final boolean echo, boolean wantEcho, boolean fixed, final Listener l) {
            AudioRecord rec = null;
            final int mySrc = src;
            AcousticEchoCanceler aec = null;
            try {
                int min = AudioRecord.getMinBufferSize(Segmenter.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                // Μεγάλος buffer (2 δευτ.) ώστε να μη χάνεται ήχος όσο γίνεται η αναγνώριση
                rec = new AudioRecord(echo ? MediaRecorder.AudioSource.VOICE_COMMUNICATION : SOURCES[mySrc],
                        Segmenter.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, Segmenter.RATE * 4));
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) { l.onError("Το μικρόφωνο δεν άνοιξε"); return STOP; }
                if (echo && AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(rec.getAudioSessionId());
                    if (aec != null) aec.setEnabled(true);
                }
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    try { rec.setPreferredMicrophoneDirection(android.media.MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER); } catch (Throwable ignored) { }
                }
                rec.startRecording();
                Diag.log("μικρόφωνο: πηγή=" + (echo ? "με αφαίρεση ήχου" : "είσοδος " + (mySrc + 1)) + " AEC διαθέσιμο=" + AcousticEchoCanceler.isAvailable()
                        + " ενεργό=" + (aec != null && aec.getEnabled()) + " γράφει=" + (rec.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING));
                boolean anySound = false;
                float max = 0, sum = 0;
                Segmenter seg = new Segmenter();
                short[] s = new short[Segmenter.FRAME];
                float[] f = new float[Segmenter.FRAME];
                int n = 0;
                float[] ring = new float[WIN];
                float loudest = 0;
                while (on) {
                    int got = 0;
                    while (on && got < s.length) {
                        int r = rec.read(s, got, s.length - got);
                        if (r < 0) { l.onError("Το μικρόφωνο σταμάτησε (" + r + ")"); return STOP; }
                        got += r;
                    }
                    if (!on) break;
                    if (!echo && src != mySrc) return SWITCH;
                    for (int i = 0; i < f.length; i++) f[i] = s[i] / 32768f;
                    for (short v : s) if (v != 0) { anySound = true; break; }
                    Separator sp = separator;
                    java.util.List<float[]> clean = sp == null ? java.util.Collections.singletonList(f.clone()) : sp.mic(f);
                    for (float[] g : clean) {
                    System.arraycopy(g, 0, ring, ((n % (WIN / Segmenter.FRAME)) * Segmenter.FRAME), Segmenter.FRAME);
                    final float[] w = seg.push(g);
                    loudest = Math.max(loudest * 0.97f, seg.level());
                    max = Math.max(max, seg.level()); sum += seg.level();
                    String no = seg.takeReject();
                    if (no != null) { Diag.ignored++; Diag.log("ήχος που δεν ελέγχθηκε: " + no); }
                    if (++n % 5 == 0) l.onLevel(seg.level());
                    if (n % 25 == 0 && n >= WIN / Segmenter.FRAME && loudest > seg.minLevel) {
                        int at = (n % (WIN / Segmenter.FRAME)) * Segmenter.FRAME;
                        final float[] x = new float[WIN];
                        System.arraycopy(ring, at, x, 0, WIN - at);
                        System.arraycopy(ring, 0, x, WIN - at, at);
                        think(() -> { try { l.onWindow(x); } catch (Throwable t) { Diag.log("αναγνώριση: " + t); } });
                    }
                    if (n % 150 == 0) {
                        Diag.log(String.format(java.util.Locale.US, "ήχος 3 δευτ: μέσος %.4f μέγιστος %.4f, ένταση βίντεο %d%s", sum / 150, max,
                                ((AudioManager) c.getSystemService(Context.AUDIO_SERVICE)).getStreamVolume(AudioManager.STREAM_MUSIC), silenced(rec) ? " ΤΟ ANDROID ΕΚΛΕΙΣΕ ΤΟ ΜΙΚΡΟΦΩΝΟ" : ""));
                        if (sp != null) Diag.log(String.format(java.util.Locale.US, "διαχωρισμός: ήχος από μέσα %.4f, συγχρονισμός %s (%d ms, %.0f, αλλαγές %d), αφαίρεσε %.1f dB, δεν πρόλαβε %d",
                                sp.refLevel(), sp.locked() ? "ναι" : "όχι", sp.offset() / 16, sp.peak(), sp.moves, sp.reductionDb(), skipped.getAndSet(0)));
                        max = 0; sum = 0;
                        if (!fixed && wantEcho && speakerPlays(c) != echo) { Diag.log("άλλαξε η ένταση, αλλάζω πηγή μικροφώνου"); return SWITCH; }
                        if (!anySound) { Diag.log("μόνο σιωπή, αλλάζω πηγή μικροφώνου"); return SILENT; }
                    }
                    if (w != null) {
                        final float loud = seg.loudness();
                        think(() -> { try { l.onWord(w, loud); } catch (Throwable t) { Diag.log("αναγνώριση: " + t); } });
                    }
                    }
                }
            } catch (Throwable t) {
                l.onError("Σφάλμα: " + t);
            } finally {
                if (aec != null) aec.release();
                if (rec != null) { try { rec.stop(); } catch (Throwable ignored) { } rec.release(); }
            }
        return STOP;
    }

    private static boolean silenced(AudioRecord r) {
        if (android.os.Build.VERSION.SDK_INT < 29) return false;
        AudioRecordingConfiguration c = r.getActiveRecordingConfiguration();
        return c != null && c.isClientSilenced();
    }

    void stop() {
        on = false;
        Thread t = thread;
        thread = null;
        if (brain != null) brain.shutdownNow();
        if (t != null && t != Thread.currentThread()) {
            try { t.join(1500); } catch (InterruptedException ignored) { }
        }
    }
}
