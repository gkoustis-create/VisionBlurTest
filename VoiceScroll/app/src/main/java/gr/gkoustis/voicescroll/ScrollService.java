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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Κλειδωμένο σε τέσσερις κινήσεις: επόμενο, προηγούμενο, στάση, ένα like. Μόνο μέσα στο TikTok και στο Instagram. */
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
            schedule();
            String f = front();
            // Στα story το Instagram προχωράει μόνο του, και σε συνομιλία δεν έχει τι να κυλήσει
            if (!f.isEmpty() && APPS.contains(f)) where(f, w -> { if (!scrolling) return; if (w == Where.VIDEO) swipeNext(); else if (w == Where.FEED) nextPost(f, 4, ask); });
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
            if (c == Commands.Cmd.STOP) { halt(); say("⏸  STOP"); Diag.log("εντολή STOP"); } // πρώτα σταματάει
            String f = front();
            if (c == Commands.Cmd.STOP) {
                if (hasStories(f)) where(f, w -> { if (w == Where.STORY) hold(); });
                return;
            }
            Diag.log("εντολή " + c + ", μπροστά είναι " + f);
            if (!APPS.contains(f) || f.isEmpty()) { say(getString(R.string.pill_open)); return; }
            if (c == Commands.Cmd.NEXT) {
                scrolling = true;
                schedule();
                where(f, w -> {
                    say(w == Where.STORY ? "▶  NEXT" : "▼  NEXT");
                    if (w == Where.STORY) tapStory(0.93f); else if (w == Where.VIDEO) swipeNext(); else if (w == Where.FEED) nextPost(f, 4, ask);
                });
            } else if (c == Commands.Cmd.BACK) {
                halt(); // γύρισε για να δει κάτι: μένει εκεί μέχρι το επόμενο next
                where(f, w -> {
                    say(w == Where.STORY ? "◀  BACK" : "▲  BACK");
                    if (w == Where.STORY) tapStory(0.07f); else if (w == Where.VIDEO) swipe(true); else if (w == Where.FEED) previousPost(f, 6, ask, 0);
                });
            } else if (c == Commands.Cmd.LIKE) {
                if (hasStories(f)) { where(f, w -> {
                    if (w == Where.VIDEO || w == Where.FEED) like(); else if (w == Where.STORY) likeStory(f); else say(getString(R.string.pill_nolike));
                }); return; }
                like();
            }
        });
    }

    private long movedAt = -10000;

    private void like() {
        // Όσο το βίντεο γλιστράει ακόμα, ένα πάτημα θα το σταματούσε και θα γύριζε πίσω
        long wait = movedAt + 1000 - android.os.SystemClock.elapsedRealtime();
        if (wait > 0) {
            Diag.log("το like περιμένει " + wait + " ms να κάτσει το βίντεο");
            if (scrolling) schedule();
            h.postDelayed(this::like, wait);
            return;
        }
        // Σε live το διπλό πάτημα θα έμπαινε μέσα στη μετάδοση
        liveUntil = android.os.SystemClock.elapsedRealtime() + 250;
        if (isLive(getRootInActiveWindow(), 0)) { say(getString(R.string.pill_live)); return; }
        doubleTap();
        say("♥  LIKE");
        if (scrolling) schedule(); // το βίντεο μένει ολόκληρο τον χρόνο του μετά το like
    }

    // --- Instagram: άλλη κίνηση στα story, άλλη στα Reels, καμία στις συνομιλίες

    private enum Where { VIDEO, FEED, STORY, CHAT }
    private interface Then { void go(Where w); }
    private final ExecutorService look = Executors.newSingleThreadExecutor();
    private volatile Where last = Where.VIDEO;
    private volatile int ask = 0;

    /** Το TikTok δεν έχει τέτοιες οθόνες εδώ: δεν ρωτάει τίποτα και δεν καθυστερεί. */
    private static boolean hasStories(String f) {
        return f.equals("com.instagram.android") || (!f.isEmpty() && f.equals(BuildConfig.CI_TARGET));
    }

    /** Ρωτάει σε ποια οθόνη είναι, σε άλλο νήμα. Αν το Instagram αργεί πάνω από μισό δευτ., πάει με την τελευταία απάντηση. */
    private void where(final String f, final Then then) {
        if (!hasStories(f)) { then.go(Where.VIDEO); return; }
        final int me = ++ask;
        final boolean[] done = {false};
        final long t0 = android.os.SystemClock.elapsedRealtime();
        final Runnable late = () -> {
            if (done[0]) return;
            done[0] = true;
            Diag.log("η οθόνη άργησε, πάω με " + last);
            if (me == ask) then.go(last);
        };
        h.postDelayed(late, 500);
        look.execute(() -> {
            Where w = last;
            try {
                AccessibilityNodeInfo r = getRootInActiveWindow();
                w = find(r, f, "reel_viewer_root") != null ? Where.STORY
                        : find(r, f, "row_thread_composer_edittext") != null || find(r, f, "message_list") != null ? Where.CHAT
                        : find(r, f, "clips_viewer_view_pager") != null ? Where.VIDEO
                        : find(r, f, "row_feed_profile_header") != null || find(r, f, "media_group") != null ? Where.FEED : Where.VIDEO;
            } catch (Throwable t) { Diag.log("οθόνη: " + t); }
            final Where got = w;
            last = got;
            h.post(() -> {
                h.removeCallbacks(late);
                if (done[0]) return;
                done[0] = true;
                Diag.log("οθόνη " + got + " σε " + (android.os.SystemClock.elapsedRealtime() - t0) + " ms");
                if (me == ask) then.go(got); // αν ήρθε νεότερη εντολή, ισχύει εκείνη
            });
        });
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo r, String f, String id) {
        if (r == null) return null;
        for (AccessibilityNodeInfo n : r.findAccessibilityNodeInfosByViewId(f + ":id/" + id)) if (n.isVisibleToUser()) return n;
        return null;
    }

    /**
     * Αρχική ροή: οι αναρτήσεις κυλάνε ελεύθερα και έχουν διαφορετικό ύψος. Βρίσκει πού αρχίζει η επόμενη και
     * τη φέρνει στην κορυφή, χωρίς φόρα. Αν δεν φαίνεται ακόμα, κατεβαίνει λίγο και ξανακοιτάζει.
     */
    private void nextPost(final String f, final int tries, final int me) {
        look.execute(() -> {
            try {
                AccessibilityNodeInfo r = getRootInActiveWindow(), list = null;
                if (r == null || me != ask) return;
                for (AccessibilityNodeInfo n : r.findAccessibilityNodeInfosByViewId("android:id/list")) if (n.isVisibleToUser()) { list = n; break; }
                if (list == null) { h.post(this::swipeNext); return; }
                Rect l = new Rect(), b = new Rect();
                list.getBoundsInScreen(l);
                int best = Integer.MAX_VALUE;
                for (AccessibilityNodeInfo n : r.findAccessibilityNodeInfosByViewId(f + ":id/row_feed_profile_header")) {
                    if (!n.isVisibleToUser()) continue;
                    n.getBoundsInScreen(b);
                    if (b.top > l.top + l.height() * 0.05f) best = Math.min(best, b.top - l.top);
                }
                boolean seen = best != Integer.MAX_VALUE;
                int max = Math.round(l.height() * 0.62f), go = Math.min(max, seen ? best : Math.round(l.height() * 0.5f));
                Diag.log("ανάρτηση: " + (seen ? "αρχίζει σε " + best : "δεν φαίνεται ακόμα") + ", κατεβαίνω " + go);
                boolean more = (!seen || best > max) && tries > 1;
                drag(l, go);
                if (more) h.postDelayed(() -> { if (me == ask) nextPost(f, tries - 1, me); }, 850);
            } catch (Throwable t) { Diag.log("ανάρτηση: " + t); }
        });
    }

    /** Προηγούμενη ανάρτηση: ανεβαίνει μέχρι να φανεί η αρχή της και τη φέρνει στην κορυφή. cur = πού περιμένει τη σημερινή. */
    private void previousPost(final String f, final int tries, final int me, final int cur) {
        look.execute(() -> {
            try {
                AccessibilityNodeInfo r = getRootInActiveWindow(), list = null;
                if (r == null || me != ask) return;
                for (AccessibilityNodeInfo n : r.findAccessibilityNodeInfosByViewId("android:id/list")) if (n.isVisibleToUser()) { list = n; break; }
                if (list == null) { h.post(() -> swipe(true)); return; }
                Rect l = new Rect(), b = new Rect();
                list.getBoundsInScreen(l);
                int found = -1, part = 0, whole = 0;
                for (AccessibilityNodeInfo n : r.findAccessibilityNodeInfosByViewId(f + ":id/row_feed_profile_header")) {
                    if (!n.isVisibleToUser()) continue;
                    n.getBoundsInScreen(b);
                    whole = Math.max(whole, b.height());
                    // η πιο χαμηλή κεφαλίδα που είναι πάνω από τη σημερινή ανάρτηση
                    if (b.top - l.top < cur - l.height() * 0.08f && b.top - l.top > found) { found = b.top - l.top; part = b.height(); }
                }
                if (found >= 0) {
                    int go = found > 4 ? found : part - whole; // μισοκομμένη στην κορυφή: λίγο ακόμα πάνω
                    Diag.log("προηγούμενη ανάρτηση: αρχίζει σε " + found + ", διορθώνω " + go);
                    if (Math.abs(go) > 8) drag(l, go);
                    return;
                }
                // Στην κορυφή της ροής το σύρσιμο θα έκανε ανανέωση και θα χανόταν ό,τι έβλεπες
                if (tries <= 0 || !list.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)) {
                    Diag.log("προηγούμενη ανάρτηση: είναι η πρώτη"); return;
                }
                final int up = Math.round(l.height() * 0.5f);
                drag(l, -up);
                h.postDelayed(() -> { if (me == ask) previousPost(f, tries - 1, me, cur + up); }, 850);
            } catch (Throwable t) { Diag.log("προηγούμενη ανάρτηση: " + t); }
        });
    }

    /** Σύρσιμο ακριβώς τόσο (αρνητικό = προς τα πίσω): στο τέλος το δάχτυλο κινείται μόνο στο πλάι, ώστε η λίστα να μην πάρει φόρα. */
    private void drag(Rect l, int dist) {
        float x = l.centerX(), y = l.top + l.height() * (dist < 0 ? 0.22f : 0.84f);
        dist += (dist < 0 ? -1 : 1) * android.view.ViewConfiguration.get(this).getScaledTouchSlop(); // όσο χάνεται μέχρι να πιάσει το σύρσιμο
        Path p = new Path();
        p.moveTo(x, y);
        y -= dist;
        p.lineTo(x, y);
        float side = 0;
        for (int i = 0; i < 4; i++) { p.lineTo(x + (i % 2 == 0 ? 80 : 0), y); side += 80; }
        int ms = Math.max(300, Math.round((Math.abs(dist) + side) / 2.2f)); // το πλάι κρατάει ~145 ms
        if (ms > 640) ms = 640;
        send(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), "ανάρτηση");
    }

    /** Στο story ένα πάτημα στη δεξιά άκρη πάει στην επόμενη εικόνα και στην αριστερή στην προηγούμενη. Η κίνηση προς τα πάνω εκεί ανοίγει τις αντιδράσεις. */
    private void tapStory(float x) {
        Point s = size();
        Path p = new Path();
        p.moveTo(s.x * x, s.y * 0.40f);
        send(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 50)).build(), x > 0.5f ? "επόμενο story" : "προηγούμενο story");
    }

    /** Το story περιμένει όσο το κρατάς πατημένο· το κρατάει έως ένα λεπτό ή μέχρι την επόμενη κίνηση. */
    private void hold() {
        Point s = size();
        Path p = new Path();
        p.moveTo(s.x * 0.93f, s.y * 0.40f);
        send(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0,
                Math.min(59000, GestureDescription.getMaxGestureDuration()))).build(), "κράτημα story");
    }

    /** Στο story το διπλό πάτημα θα προσπερνούσε δύο εικόνες· πατάει την καρδιά του, και ποτέ δεύτερη φορά. */
    private void likeStory(final String f) {
        look.execute(() -> {
            boolean ok = false;
            try {
                AccessibilityNodeInfo n = find(getRootInActiveWindow(), f, "toolbar_like_button");
                ok = n != null && (n.isSelected() || n.performAction(AccessibilityNodeInfo.ACTION_CLICK));
                Diag.log("καρδιά story: " + (n == null ? "δεν υπάρχει" : n.isSelected() ? "είχε ήδη" : ok ? "έγινε" : "ΔΕΝ ΣΤΑΛΘΗΚΕ"));
            } catch (Throwable t) { Diag.log("καρδιά story: " + t); }
            say(ok ? "♥  LIKE" : getString(R.string.pill_nolike));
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
        if (!BuildConfig.CI_TARGET.isEmpty()) h.postDelayed(() -> command(Commands.Cmd.BACK), 15000);
        if (!BuildConfig.CI_TARGET.isEmpty()) h.postDelayed(() -> command(Commands.Cmd.STOP), 12500);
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
    private void swipeNext() { swipe(false); }

    private void swipe(boolean back) {
        switch (way++ % 3) {
            case 0: swipe(0.42f + rnd.nextFloat() * 0.16f, 0.74f, 0.30f, 260, back); break;
            case 1: swipe(0.22f + rnd.nextFloat() * 0.08f, 0.84f, 0.34f, 300, back); break; // από τη λεζάντα
            default: swipe(0.76f + rnd.nextFloat() * 0.04f, 0.80f, 0.28f, 280, back);        // δεξιά, όπως με τον αντίχειρα
        }
    }

    private void swipe(float x, float from, float to, int ms, boolean back) {
        if (back) { float t = from; from = to; to = t; }
        movedAt = android.os.SystemClock.elapsedRealtime();
        Point s = size();
        Path p = new Path();
        p.moveTo(s.x * x, s.y * from);
        p.lineTo(s.x * x, s.y * to);
        send(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), back ? "πίσω" : "scroll");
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
