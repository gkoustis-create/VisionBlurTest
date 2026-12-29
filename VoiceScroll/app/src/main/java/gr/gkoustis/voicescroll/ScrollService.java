package gr.gkoustis.voicescroll;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/** Κλειδωμένο σε τρεις κινήσεις: επόμενο βίντεο, στάση, ένα like. Μόνο μέσα στο TikTok και στο Instagram. */
public class ScrollService extends AccessibilityService {
    static volatile ScrollService instance;
    private static final Set<String> APPS = new HashSet<>(Arrays.asList("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.instagram.android", BuildConfig.CI_TARGET));

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private boolean scrolling = false;
    private int held = 0;
    private TextView pill;
    private final Runnable next = new Runnable() {
        @Override public void run() {
            if (!scrolling) return;
            // Αν μιλάς εκείνη την ώρα, περιμένει (έως 2,5 δευτ.) για να μη φύγει το βίντεο πριν καταλάβει τη λέξη
            if (held < 5 && !Mic.speakerPlays(ScrollService.this) && ListenService.someoneSpeaks()) {
                held++;
                h.postDelayed(this, 500);
                return;
            }
            if (held > 0) Diag.log("περίμενε " + held * 500 + " ms γιατί μιλούσες");
            if (inApp()) swipeNext();
            schedule();
        }
    };

    @Override protected void onServiceConnected() { instance = this; Diag.log("η Προσβασιμότητα συνδέθηκε"); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { halt(); }
    @Override public boolean onUnbind(Intent i) { Diag.log("η Προσβασιμότητα αποσυνδέθηκε"); halt(); hidePill(); instance = null; return super.onUnbind(i); }

    /** Καλείται από οποιοδήποτε νήμα. */
    void command(final Commands.Cmd c) {
        final long heard = android.os.SystemClock.elapsedRealtime();
        h.post(() -> {
            long late = android.os.SystemClock.elapsedRealtime() - heard;
            if (late > 150) Diag.log("η εντολή περίμενε " + late + " ms");
            if (c == Commands.Cmd.STOP) { halt(); say("⏸  STOP"); Diag.log("εντολή STOP"); return; } // πρώτα σταματάει
            String f = front();
            Diag.log("εντολή " + c + ", μπροστά είναι " + f);
            if (!APPS.contains(f) || f.isEmpty()) { say(getString(R.string.pill_open)); return; }
            if (c == Commands.Cmd.NEXT) {
                scrolling = true;
                say("▼  NEXT");
                swipeNext();
                schedule();
            } else if (c == Commands.Cmd.LIKE) {
                // Σε live το διπλό πάτημα θα έμπαινε μέσα στη μετάδοση
                liveUntil = android.os.SystemClock.elapsedRealtime() + 250;
                if (isLive(getRootInActiveWindow(), 0)) { say(getString(R.string.pill_live)); return; }
                doubleTap();
                say("♥  LIKE");
                if (scrolling) schedule(); // το βίντεο μένει ολόκληρο τον χρόνο του μετά το like
            }
        });
    }

    void halt() { scrolling = false; h.removeCallbacks(next); }

    private void schedule() {
        held = 0;
        h.removeCallbacks(next);
        h.postDelayed(next, Store.seconds(this) * 1000L);
    }

    private String front() {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        return r == null ? "άγνωστο" : String.valueOf(r.getPackageName());
    }

    private boolean inApp() {
        String f = front();
        return !f.isEmpty() && APPS.contains(f);
    }

    private void send(GestureDescription g, final String what) {
        boolean ok = dispatchGesture(g, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription d) { Diag.log("κίνηση " + what + ": έγινε"); }
            @Override public void onCancelled(GestureDescription d) { Diag.log("κίνηση " + what + ": ΑΚΥΡΩΘΗΚΕ"); }
        }, null);
        if (!ok) Diag.log("κίνηση " + what + ": ΔΕΝ ΣΤΑΛΘΗΚΕ");
    }

    /** Δοκιμή χωρίς φωνή: ένα scroll σε 6 δευτερόλεπτα. */
    void testScroll() {
        Diag.log("δοκιμή κίνησης σε 6 δευτ.");
        say("Δοκιμή scroll σε 6 δευτ.");
        h.postDelayed(() -> command(Commands.Cmd.NEXT), 6000);
        if (!BuildConfig.CI_TARGET.isEmpty()) h.postDelayed(() -> command(Commands.Cmd.LIKE), 10800);
        h.postDelayed(() -> { halt(); if (!ListenService.running) hidePill(); }, 12000);
    }

    private Point size() {
        Point p = new Point();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealSize(p);
        return p;
    }

    private int way = 0;

    /**
     * Επόμενο βίντεο. Αλλάζει σημείο κάθε φορά: σε αναρτήσεις με φωτογραφίες η κίνηση σε ένα σημείο μπορεί να χαθεί,
     * οπότε η επόμενη περνάει από αλλού. ΔΕΝ διαβάζει την οθόνη, γιατί αυτό καθυστερούσε τις εντολές κατά δευτερόλεπτα.
     */
    private void swipeNext() {
        switch (way++ % 3) {
            case 0: swipe(0.42f + rnd.nextFloat() * 0.16f, 0.74f, 0.30f, 260); break;
            case 1: swipe(0.22f + rnd.nextFloat() * 0.08f, 0.84f, 0.34f, 300); break; // από τη λεζάντα
            default: swipe(0.76f + rnd.nextFloat() * 0.04f, 0.80f, 0.28f, 280);        // δεξιά, όπως με τον αντίχειρα
        }
    }

    private void swipe(float x, float from, float to, int ms) {
        Point s = size();
        Path p = new Path();
        p.moveTo(s.x * x, s.y * from);
        p.lineTo(s.x * x, s.y * to);
        send(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), "scroll");
    }

    private void doubleTap() {
        Point s = size();
        float x = s.x / 2f, y = s.y * 0.45f;
        Path a = new Path(); a.moveTo(x, y);
        Path b = new Path(); b.moveTo(x + 2, y + 2);
        send(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(a, 0, 40))
                .addStroke(new GestureDescription.StrokeDescription(b, 130, 40)).build(), "like");
    }

    private long liveUntil;

    private boolean isLive(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 45 || android.os.SystemClock.elapsedRealtime() > liveUntil) return false;
        CharSequence t = n.getText();
        if (t == null || t.length() == 0) t = n.getContentDescription();
        if (t != null && t.length() <= 22 && n.isVisibleToUser()) {
            String l = t.toString().toLowerCase(Locale.ROOT);
            if (l.contains("live") || l.contains("ζωντανά") || l.contains("ζωντανή")) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (r.centerY() > size().y * 0.12f) return true;
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) if (isLive(n.getChild(i), depth + 1)) return true;
        return false;
    }

    // --- μικρή ένδειξη πάνω στην οθόνη· δεν πιάνει ποτέ αγγίγματα

    void say(final String text) {
        h.post(() -> {
            try {
                if (pill == null) {
                    pill = new TextView(this);
                    pill.setTextColor(Color.WHITE);
                    pill.setTextSize(15);
                    pill.setPadding(34, 16, 34, 16);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(0xCC111111);
                    bg.setCornerRadius(60);
                    pill.setBackground(bg);
                    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                            PixelFormat.TRANSLUCENT);
                    lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                    lp.y = 230;
                    ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(pill, lp);
                }
                pill.setText(text);
            } catch (Throwable ignored) { }
        });
    }

    void hidePill() {
        h.post(() -> {
            if (pill != null) {
                try { ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(pill); } catch (Throwable ignored) { }
                pill = null;
            }
        });
    }
}
