package gr.gkoustis.faketok;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;

/** Μιμείται story του Instagram: δεξί πάτημα = επόμενο, σύρσιμο πάνω = αντιδράσεις (λάθος), κράτημα = παύση. */
public class Story extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout f = new FrameLayout(this);
        f.setId(R.id.reel_viewer_root);
        f.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        Button like = new Button(this);
        like.setId(R.id.toolbar_like_button);
        like.setText("heart");
        like.setOnClickListener(v -> { log("like"); v.setSelected(true); });
        f.addView(like, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT));
        setContentView(f);
        GestureDetector g = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) { float x = e.getRawX() / getResources().getDisplayMetrics().widthPixels; log(x > 0.7f ? "next" : x < 0.25f ? "prev" : "WRONG tap"); return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent c, float x, float y) { log("WRONG swipe"); return true; }
            @Override public void onLongPress(MotionEvent e) { log("pause"); }
        });
        f.setOnTouchListener((v, e) -> g.onTouchEvent(e));
    }
    private static void log(String s) { Log.i("FAKESTORY", "FAKESTORY " + s); }
}
