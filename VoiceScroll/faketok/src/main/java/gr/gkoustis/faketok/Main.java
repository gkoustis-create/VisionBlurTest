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
        GestureDetector g = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent c, float vx, float vy) { if (vy < 0) { Log.i("FAKETOK", "FAKETOK scroll"); t.append("\nscroll"); } return true; }
            @Override public boolean onDoubleTap(MotionEvent e) { Log.i("FAKETOK", "FAKETOK doubletap"); t.append("\ndoubletap"); return true; }
        });
        t.setOnTouchListener((v, e) -> g.onTouchEvent(e));
    }
}
