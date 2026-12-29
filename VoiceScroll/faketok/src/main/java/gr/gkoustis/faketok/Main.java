package gr.gkoustis.faketok;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.widget.TextView;

public class Main extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setText("gesture test");
        setContentView(t);
        new Thread(() -> { // ήχος για να ελεγχθεί η εσωτερική λήψη
            android.media.AudioTrack a = new android.media.AudioTrack.Builder().setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
                    .setAudioFormat(new android.media.AudioFormat.Builder().setSampleRate(44100).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO).build()).build();
            a.play();
            java.util.Random r = new java.util.Random();
            short[] s = new short[4410];
            while (true) { for (int i = 0; i < s.length; i++) s[i] = (short) (r.nextGaussian() * 4000); a.write(s, 0, s.length); }
        }).start();
        GestureDetector g = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent c, float vx, float vy) { if (vy < 0) { Log.i("FAKETOK", "FAKETOK scroll"); t.append("\nscroll"); } return true; }
            @Override public boolean onDoubleTap(MotionEvent e) { Log.i("FAKETOK", "FAKETOK doubletap"); t.append("\ndoubletap"); return true; }
        });
        t.setOnTouchListener((v, e) -> g.onTouchEvent(e));
    }
}
