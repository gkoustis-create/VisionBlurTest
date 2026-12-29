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
        // Μιμείται ανάρτηση με φωτογραφίες: οι κινήσεις στο κέντρο χάνονται, από τη λεζάντα περνάνε
        final TextView t = new TextView(this);
        t.setText("@photo_creator five photos post");
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        final TextView cap = new TextView(this);
        cap.setText("caption of the photo post");
        final TextView log = new TextView(this);
        box.addView(t); box.addView(cap); box.addView(log);
        setContentView(box);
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
            @Override public boolean onFling(MotionEvent a, MotionEvent c, float vx, float vy) { if (vy > 0) Log.i("FAKETOK", "FAKETOK prev"); if (vy < 0) {
                    float x = a.getRawX() / getResources().getDisplayMetrics().widthPixels;
                    if (x > 0.35f && x < 0.65f) Log.i("FAKETOK", "FAKETOK stuck on photos");
                    else { Log.i("FAKETOK", "FAKETOK scroll"); t.setText("@next_creator a video"); cap.setText("another caption"); log.append("scroll "); }
                } return true; }
            @Override public boolean onDoubleTap(MotionEvent e) { Log.i("FAKETOK", "FAKETOK doubletap"); log.append("doubletap"); return true; }
        });
        box.setOnTouchListener((v, e) -> g.onTouchEvent(e));
    }
}
