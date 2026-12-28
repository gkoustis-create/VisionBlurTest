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
    private List<float[]> words(String wav) throws Exception {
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
                for (int i = 0; i < f.length; i++) f[i] = (short) ((b[2 * i] & 255) | (b[2 * i + 1] << 8)) / 32768f;
                float[] w = s.push(f);
                if (w != null) out.add(w);
            }
        } catch (EOFException e) { return out; }
    }

    @Test public void learnsAndObeys() throws Exception {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Engine e = Engine.get(c);
        Commands.Cmd[] order = {Commands.Cmd.SCROLL, Commands.Cmd.STOP, Commands.Cmd.LIKE};
        Store.Voice v = new Store.Voice();
        List<float[]> en = words("enroll.wav");
        assertEquals(9, en.size());
        for (int i = 0; i < 9; i++) {
            v.alias.get(order[i / 3]).add(Commands.clean(e.hear(en.get(i))));
            v.prints.get(order[i / 3]).add(e.print(en.get(i)));
        }
        Store.saveVoice(c, v);
        v = Store.loadVoice(c);
        Commands.Cmd[] want = {Commands.Cmd.LIKE, Commands.Cmd.SCROLL, Commands.Cmd.STOP};
        List<float[]> own = words("own.wav"), other = words("other.wav");
        assertEquals(3, own.size());
        for (int i = 0; i < 3; i++) {
            long t = System.currentTimeMillis();
            Judge.Verdict r = Judge.judge(e, v, true, 0.5f, own.get(i), 100);
            Log.i("VS_TEST", "own " + r.describe() + " " + (System.currentTimeMillis() - t) + "ms");
            assertEquals(want[i], r.cmd);
            assertTrue(r.describe(), r.accepted);
        }
        for (float[] w : other) {
            Judge.Verdict r = Judge.judge(e, v, true, 0.5f, w, 100);
            Log.i("VS_TEST", "other " + r.describe());
            assertFalse(r.describe(), r.accepted);
        }
    }
}
