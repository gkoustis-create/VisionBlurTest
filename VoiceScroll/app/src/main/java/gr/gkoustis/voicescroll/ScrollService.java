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

/** Κλειδωμένο σε τρεις κινήσεις: επόμενο βίντεο, στάση, ένα like. Μόνο μέσα στο TikTok. */
public class ScrollService extends AccessibilityService {
    static volatile ScrollService instance;
    private static final Set<String> TIKTOK = new HashSet<>(Arrays.asList("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", BuildConfig.CI_TARGET));

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private boolean scrolling = false;
    private TextView pill;
    private final Runnable next = new Runnable() {
        @Override public void run() {
            if (!scrolling) return;
            if (inTikTok()) swipeNext();
            schedule();
        }
    };

    @Override protected void onServiceConnected() { instance = this; Diag.log("η Προσβασιμότητα συνδέθηκε"); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { halt(); }
    @Override public boolean onUnbind(Intent i) { Diag.log("η Προσβασιμότητα αποσυνδέθηκε"); halt(); hidePill(); instance = null; return super.onUnbind(i); }

    /** Καλείται από οποιοδήποτε νήμα. */
    void command(final Commands.Cmd c) {
        h.post(() -> {
            Diag.log("εντολή " + c + ", μπροστά είναι " + front());
            if (c == Commands.Cmd.STOP) { halt(); say("⏸  STOP"); return; }
            if (!inTikTok()) { say("Άνοιξε το TikTok"); return; }
            if (c == Commands.Cmd.NEXT) {
                scrolling = true;
                say("▼  NEXT");
                swipeNext();
                schedule();
            } else if (c == Commands.Cmd.LIKE) {
                // Σε live το διπλό πάτημα θα έμπαινε μέσα στη μετάδοση
                if (isLive(getRootInActiveWindow(), 0)) { say("Είναι live – χωρίς like"); return; }
                doubleTap();
                say("♥  LIKE");
            }
        });
    }

    void halt() { scrolling = false; nextId++; h.removeCallbacks(next); }

    private void schedule() {
        h.removeCallbacks(next);
        h.postDelayed(next, Store.seconds(this) * 1000L);
    }

    private String front() {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        return r == null ? "άγνωστο" : String.valueOf(r.getPackageName());
    }

    private boolean inTikTok() {
        String f = front();
        return !f.isEmpty() && TIKTOK.contains(f);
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

    private int nextId = 0;

    /**
     * Επόμενο βίντεο, με έλεγχο ότι όντως άλλαξε. Σε αναρτήσεις με πολλές φωτογραφίες το κέντρο της οθόνης
     * «ανήκει» στις φωτογραφίες και η κίνηση μπορεί να χαθεί, οπότε δοκιμάζει και αλλού.
     */
    private void swipeNext() {
        final int id = ++nextId;
        attempt(id, 0, signature());
    }

    private void attempt(final int id, final int n, final Set<String> before) {
        if (id != nextId) return;
        if (n == 0) swipe(0.42f + rnd.nextFloat() * 0.16f, 0.74f, 0.30f, 260);
        else if (n == 1) { if (!scrollList()) { attempt(id, 2, before); return; } }
        else if (n == 2) swipe(0.22f + rnd.nextFloat() * 0.08f, 0.86f, 0.34f, 320);   // στη λεζάντα, κάτω από τις φωτογραφίες
        else if (n == 3) swipe(0.93f, 0.66f, 0.16f, 240);                                // στη δεξιά άκρη
        else { Diag.log("scroll: δεν άλλαξε μετά από 4 τρόπους"); return; }
        h.postDelayed(() -> check(id, n, before, true), 900);
    }

    /** Κοιτάζει δύο φορές πριν πει ότι κόλλησε, για να μην προσπεράσει βίντεο. */
    private void check(final int id, final int n, final Set<String> before, boolean again) {
        if (id != nextId || !inTikTok()) return;
        Set<String> now = signature();
        if (before.size() < 2 || now.size() < 2 || changed(before, now)) {
            if (n > 0) Diag.log("scroll: πέρασε με τον τρόπο " + (n + 1));
        } else if (again) h.postDelayed(() -> check(id, n, before, false), 600);
        else {
            Diag.log("scroll: δεν άλλαξε με τον τρόπο " + (n + 1) + ", δοκιμάζω άλλον");
            attempt(id, n + 1, before);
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

    /** Ζητάει από την ίδια τη λίστα των βίντεο να προχωρήσει, χωρίς άγγιγμα. */
    private boolean scrollList() {
        AccessibilityNodeInfo best = tallest(getRootInActiveWindow(), 0, null);
        boolean ok = best != null && best.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId());
        Diag.log("κίνηση λίστας: " + (best == null ? "δεν βρέθηκε" : ok ? "έγινε" : "όχι"));
        return ok;
    }

    private AccessibilityNodeInfo tallest(AccessibilityNodeInfo n, int depth, AccessibilityNodeInfo best) {
        if (n == null || depth > 45) return best;
        if (n.isScrollable() && n.isVisibleToUser() && n.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN)
                && height(n) > size().y * 0.6f && (best == null || height(n) > height(best))) best = n;
        for (int i = 0; i < n.getChildCount(); i++) best = tallest(n.getChild(i), depth + 1, best);
        return best;
    }

    private static int height(AccessibilityNodeInfo n) { Rect r = new Rect(); n.getBoundsInScreen(r); return r.height(); }

    /** Τα κείμενα της ανάρτησης (δημιουργός, λεζάντα…). Μένουν μόνο στη μνήμη, για τη σύγκριση. */
    private Set<String> signature() {
        // Το Android κρατάει προσωρινό αντίγραφο της οθόνης· αυτό το αδειάζει, αλλιώς συγκρίνει με παλιά εικόνα
        try { android.accessibilityservice.AccessibilityServiceInfo i = getServiceInfo(); if (i != null) setServiceInfo(i); } catch (Throwable ignored) { }
        Set<String> out = new HashSet<>();
        collect(getRootInActiveWindow(), 0, out);
        return out;
    }

    private void collect(AccessibilityNodeInfo n, int depth, Set<String> out) {
        if (n == null || depth > 45 || out.size() > 60) return;
        for (CharSequence t : new CharSequence[]{n.getText(), n.getContentDescription()}) {
            if (t == null || t.length() < 2 || !n.isVisibleToUser()) continue;
            String s = t.toString();
            // Αριθμοί, «2/5» και χρόνοι αλλάζουν και μέσα στην ίδια ανάρτηση
            if (!s.matches("[\\d\\s:/.,KMkm]+")) out.add(s);
        }
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), depth + 1, out);
    }

    private static boolean changed(Set<String> a, Set<String> b) {
        Set<String> same = new HashSet<>(a), all = new HashSet<>(a);
        same.retainAll(b);
        all.addAll(b);
        return all.size() - same.size() >= 2;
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

    private boolean isLive(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 45) return false;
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
