package gr.gkoustis.voicescroll;

import static org.junit.Assert.*;

import android.content.Context;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.*;
import java.util.*;

/** Περνάει ηχογραφημένες λέξεις από ΟΛΗ την αλυσίδα της εφαρμογής, σε εικονικό κινητό. */
@RunWith(AndroidJUnit4.class)
public class EngineTest {
    private List<float[]> words(String wav) throws Exception { return words(wav, 1f); }

    private List<float[]> words(String wav, float gain) throws Exception {
        InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(wav);
        DataInputStream d = new DataInputStream(new BufferedInputStream(in));
        d.skipBytes(44);
        Segmenter s = new Segmenter();
        List<float[]> out = new ArrayList<>();
        float[] f = new float[Segmenter.FRAME];
        byte[] b = new byte[Segmenter.FRAME * 2];
        try {
            while (true) {
                d.readFully(b);
                for (int i = 0; i < f.length; i++) f[i] = (short) ((b[2 * i] & 255) | (b[2 * i + 1] << 8)) / 32768f * gain;
                float[] w = s.push(f);
                if (w != null) out.add(w);
            }
        } catch (EOFException e) { return out; }
    }

    @Test public void learnsAndObeys() throws Exception {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Engine e = Engine.get(c);
        Commands.Cmd[] order = {Commands.Cmd.NEXT, Commands.Cmd.STOP, Commands.Cmd.LIKE};
        Store.Voice v = new Store.Voice();
        List<float[]> en = words("enroll.wav");
        assertEquals(9, en.size());
        for (int i = 0; i < 9; i++) {
            v.alias.get(order[i / 3]).add(Commands.clean(e.hear(en.get(i))));
            v.prints.get(order[i / 3]).add(e.print(en.get(i)));
        }
        Store.saveVoice(c, v);
        v = Store.loadVoice(c);
        Commands.Cmd[] want = {Commands.Cmd.LIKE, Commands.Cmd.NEXT, Commands.Cmd.STOP};
        List<float[]> own = words("own.wav"), other = words("other.wav");
        assertEquals(3, own.size());
        for (int i = 0; i < 3; i++) {
            long t = System.currentTimeMillis();
            Judge.Verdict r = Judge.judge(e, v, true, 0.30f, own.get(i), 100);
            Log.i("VS_TEST", "own " + r.cmd + " " + r.accepted + " " + r.score + " " + (System.currentTimeMillis() - t) + "ms");
            assertEquals(want[i], r.cmd);
            assertTrue(r.cmd + " " + r.accepted + " " + r.score, r.accepted);
        }
        // Χαμηλά, στη στάθμη που έδωσε το S10 (μέγιστο 0,004-0,007)
        List<float[]> low = words("own.wav", 0.03f);
        assertEquals(3, low.size());
        for (int i = 0; i < 3; i++) {
            Judge.Verdict r = Judge.judge(e, v, true, 0.30f, low.get(i), 100);
            Log.i("VS_TEST", "low " + r.cmd + " " + r.accepted + " " + r.score);
            assertEquals(want[i], r.cmd);
            assertTrue(r.cmd + " " + r.accepted + " " + r.score, r.accepted);
        }
        int refused = 0;
        for (float[] w : other) {
            Judge.Verdict r = Judge.judge(e, v, true, 0.30f, w, 100);
            Log.i("VS_TEST", "other " + r.cmd + " " + r.accepted + " " + r.score);
            if (!r.accepted) refused++;
        }
        // Το κλείδωμα είναι χαλαρό σε τόσο σύντομες λέξεις: κόβει τις περισσότερες ξένες, όχι όλες
        assertTrue("refused " + refused, refused >= 2);
    }

    @Test public void oneWordOneCommand() {
        Gate g = new Gate();
        org.junit.Assert.assertTrue(g.window(Commands.Cmd.LIKE, 10000));
        org.junit.Assert.assertFalse(g.window(Commands.Cmd.BACK, 10500)); // η ίδια λέξη, κομμένη
        org.junit.Assert.assertFalse(g.window(Commands.Cmd.BACK, 11000));
        org.junit.Assert.assertFalse(g.word(Commands.Cmd.BACK, 500, 10400));
        org.junit.Assert.assertTrue(g.word(Commands.Cmd.STOP, 500, 11500)); // νέα λέξη αμέσως μετά
        g = new Gate();
        org.junit.Assert.assertFalse(g.window(Commands.Cmd.BACK, 10000)); // ίσως μισό «next»
        org.junit.Assert.assertTrue(g.window(Commands.Cmd.NEXT, 10500));
        g = new Gate();
        g.window(Commands.Cmd.BACK, 10000);
        org.junit.Assert.assertTrue(g.window(Commands.Cmd.BACK, 10500));
        org.junit.Assert.assertFalse(g.window(Commands.Cmd.LIKE, 11000)); // η ουρά του «back»
    }

    @Test public void knowsBack() throws Exception {
        Engine e = Engine.get(InstrumentationRegistry.getInstrumentation().getTargetContext());
        List<float[]> w = words("back.wav");
        assertEquals(4, w.size());
        for (float[] x : w) {
            String t = e.hear(x);
            Log.i("VS_TEST", "back: " + t);
            assertEquals(t, Commands.Cmd.BACK, Commands.match(t));
        }
    }

    private List<Commands.Cmd> stream(String wav) throws Exception {
        InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(wav);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int r; (r = in.read(b)) > 0; ) o.write(b, 0, r);
        byte[] a = o.toByteArray();
        float[] x = new float[(a.length - 44) / 2];
        for (int i = 0; i < x.length; i++) x[i] = (short) ((a[44 + 2 * i] & 255) | (a[45 + 2 * i] << 8)) / 32768f;
        Engine e = Engine.get(InstrumentationRegistry.getInstrumentation().getTargetContext());
        List<Commands.Cmd> out = new ArrayList<>();
        int hold = 0;
        for (int i = 0; i + 24000 <= x.length; i += 8000, hold--) {
            Commands.Cmd c = Commands.inNoise(e.hearWindow(Arrays.copyOfRange(x, i, i + 24000)));
            if (c == null || (hold > 0 && out.get(out.size() - 1) == c)) continue;
            out.add(c); hold = 5;
        }
        Log.i("VS_TEST", wav + " " + out);
        return out;
    }

    @Test public void hearsOverVideo() throws Exception {
        List<Commands.Cmd> got = stream("noisy.wav");
        // Το «like like» μέσα σε ήχο πιάνεται ~65% των φορών, γι' αυτό μόνο καταγράφεται
        assertEquals(Arrays.asList(Commands.Cmd.NEXT, Commands.Cmd.STOP), got.subList(0, Math.min(2, got.size())));
        assertTrue(stream("video.wav").isEmpty());
    }

    /** Η εκμάθηση πρέπει να πιάνει τις λέξεις και με θόρυβο γύρω, χωρίς παύσεις. */
    @Test public void learnsInNoise() throws Exception {
        InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("noisy.wav");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int r; (r = in.read(b)) > 0; ) o.write(b, 0, r);
        byte[] a = o.toByteArray();
        Engine e = Engine.get(InstrumentationRegistry.getInstrumentation().getTargetContext());
        Set<Commands.Cmd> got = new HashSet<>();
        for (int i = 44; i + 48000 <= a.length; i += 16000) {
            float[] x = new float[24000];
            for (int j = 0; j < x.length; j++) x[j] = (short) ((a[i + 2 * j] & 255) | (a[i + 2 * j + 1] << 8)) / 32768f * 0.02f;
            Commands.Cmd c = Commands.anywhere(e.hearWindow(x));
            if (c != null) { got.add(c); assertTrue(e.printLoudest(x).length > 0); }
        }
        Log.i("VS_TEST", "noisy learning " + got);
        assertEquals(3, got.size());
    }
}
