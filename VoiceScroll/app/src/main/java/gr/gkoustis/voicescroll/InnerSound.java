package gr.gkoustis.voicescroll;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;

/** Παίρνει μέσα από το κινητό τον ήχο που παίζει το TikTok (στέρεο) και τον δίνει στον διαχωρισμό. Δεν αποθηκεύει τίποτα. */
@TargetApi(29)
final class InnerSound {
    private volatile boolean on = true;
    private final Thread t;

    @SuppressLint("MissingPermission")
    InnerSound(MediaProjection mp, final Separator sep) {
        AudioPlaybackCaptureConfiguration cfg = new AudioPlaybackCaptureConfiguration.Builder(mp)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
        final AudioRecord rec = new AudioRecord.Builder().setAudioPlaybackCaptureConfig(cfg)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(Segmenter.RATE).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
                .setBufferSizeInBytes(Segmenter.RATE * 4).build();
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) { rec.release(); throw new IllegalStateException("δεν άνοιξε"); }
        t = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            short[] s = new short[640];
            float[] l = new float[320], r = new float[320];
            try {
                rec.startRecording();
                long start = System.nanoTime(), got = 0;
                while (on) {
                    int k = rec.read(s, 0, s.length);
                    if (k <= 0) { Diag.log("ο εσωτερικός ήχος σταμάτησε (" + k + ")"); break; }
                    // Αν το κινητό δεν έδινε δεδομένα όσο δεν έπαιζε τίποτα, συμπληρώνει σιωπή για να μη χαθεί ο συγχρονισμός
                    long due = (System.nanoTime() - start) * Segmenter.RATE / 1_000_000_000L - got - k / 2;
                    if (due > 4800) { float[] z = new float[(int) Math.min(due, 48000)]; sep.ref(z, z, z.length); got += due; }
                    for (int i = 0; i < k / 2; i++) { l[i] = s[2 * i] / 32768f; r[i] = s[2 * i + 1] / 32768f; }
                    sep.ref(l, r, k / 2);
                    got += k / 2;
                }
            } catch (Throwable e) { Diag.log("εσωτερικός ήχος: " + e); }
            finally { try { rec.stop(); } catch (Throwable ignored) { } rec.release(); }
        }, "inner");
        t.start();
    }

    void stop() { on = false; try { t.join(800); } catch (InterruptedException ignored) { } }
}
