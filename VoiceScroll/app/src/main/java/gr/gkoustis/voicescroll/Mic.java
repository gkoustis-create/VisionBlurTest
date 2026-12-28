package gr.gkoustis.voicescroll;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;

/** Μικρόφωνο με ακύρωση ηχούς, που δίνει μία-μία τις μεμονωμένες λέξεις. */
final class Mic {
    interface Listener {
        void onWord(float[] word, float loudness);
        void onLevel(float level);
        void onError(String msg);
    }

    private volatile boolean on;
    private Thread thread;

    @SuppressLint("MissingPermission")
    void start(final boolean echo, final Listener l) {
        if (on) return;
        on = true;
        thread = new Thread(() -> {
            AudioRecord rec = null;
            AcousticEchoCanceler aec = null;
            try {
                int min = AudioRecord.getMinBufferSize(Segmenter.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                // Μεγάλος buffer (2 δευτ.) ώστε να μη χάνεται ήχος όσο γίνεται η αναγνώριση
                rec = new AudioRecord(echo ? MediaRecorder.AudioSource.VOICE_COMMUNICATION : MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        Segmenter.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, Segmenter.RATE * 4));
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) { l.onError("Το μικρόφωνο δεν άνοιξε"); return; }
                if (echo && AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(rec.getAudioSessionId());
                    if (aec != null) aec.setEnabled(true);
                }
                rec.startRecording();
                Segmenter seg = new Segmenter();
                short[] s = new short[Segmenter.FRAME];
                float[] f = new float[Segmenter.FRAME];
                int n = 0;
                while (on) {
                    int got = 0;
                    while (on && got < s.length) {
                        int r = rec.read(s, got, s.length - got);
                        if (r < 0) { l.onError("Το μικρόφωνο σταμάτησε (" + r + ")"); return; }
                        got += r;
                    }
                    if (!on) break;
                    for (int i = 0; i < f.length; i++) f[i] = s[i] / 32768f;
                    float[] w = seg.push(f);
                    if (++n % 5 == 0) l.onLevel(seg.level());
                    if (w != null) l.onWord(w, seg.loudness());
                }
            } catch (Throwable t) {
                l.onError("Σφάλμα: " + t);
            } finally {
                on = false;
                if (aec != null) aec.release();
                if (rec != null) { try { rec.stop(); } catch (Throwable ignored) { } rec.release(); }
            }
        }, "mic");
        thread.start();
    }

    void stop() {
        on = false;
        Thread t = thread;
        thread = null;
        if (t != null && t != Thread.currentThread()) {
            try { t.join(1500); } catch (InterruptedException ignored) { }
        }
    }
}
