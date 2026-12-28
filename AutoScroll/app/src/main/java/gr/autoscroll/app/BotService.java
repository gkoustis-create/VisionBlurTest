package gr.autoscroll.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

public class BotService extends AccessibilityService {

    public enum Mode { IDLE, LIKE_SCROLL, SCAN, UNFOLLOW, FOLLOW, SEARCH }

    public static volatile BotService instance;
    public static volatile String status = "Η υπηρεσία δεν είναι ενεργή";
    public static volatile String lastResult = "";
    public static volatile String lastDump = "";

    static final String DEF_MUTUAL = "friends,φίλοι,φίλος,φίλες";
    static final String DEF_FOLLOWING = "following,ακολουθείτε,ακολουθείς";
    static final String DEF_FOLLOW = "follow,follow back,ακολούθηση,ακολούθηση πίσω,ακολούθησε";
    static final String DEF_CONFIRM = "unfollow,διακοπή ακολούθησης,ακύρωση ακολούθησης";

    private static final Set<String> TIKTOK = new HashSet<>(
            Arrays.asList("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"));

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private volatile Mode mode = Mode.IDLE;
    private int runToken = 0;
    private Button stopBtn;

    // κατάσταση λειτουργιών λίστας
    private final Set<String> seenMutual = new LinkedHashSet<>();
    private final Set<String> seenNotMutual = new LinkedHashSet<>();
    private final Set<String> processed = new HashSet<>();
    private int idleRounds = 0;
    private int doneThisRun = 0;

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onServiceConnected() {
        try {
            super.onServiceConnected();
            instance = this;
            status = "Η υπηρεσία είναι ενεργή. Διάλεξε λειτουργία.";
        } catch (Throwable t) {
            Limits.saveCrash(this, t);
            throw t;
        }
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        stop("Η υπηρεσία απενεργοποιήθηκε");
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }

    // ---------------------------------------------------------------- control

    private void post(long delayMs, final Runnable r) {
        final int token = runToken;
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (token == runToken && mode != Mode.IDLE) r.run();
            }
        }, delayMs);
    }

    public void start(Mode m) {
        runToken++;
        mode = m;
        seenMutual.clear();
        seenNotMutual.clear();
        processed.clear();
        idleRounds = 0;
        doneThisRun = 0;
        useGesture = false;
        sinceFollow = 0;
        followEvery = nextFollowGap();
        followNext = false;
        followMisses = 0;
        sinceVisit = 0;
        visitEvery = nextVisitGap();
        visitNext = false;
        showStop();
        switch (m) {
            case LIKE_SCROLL: status = "Like & scroll ξεκίνησε"; post(500, this::likeScrollTick); break;
            case SCAN: status = "Έλεγχος λίστας ξεκίνησε"; post(500, this::scanTick); break;
            case UNFOLLOW: status = "Unfollow ξεκίνησε"; post(500, this::unfollowTick); break;
            case FOLLOW: status = "Follow ξεκίνησε"; post(500, this::followTick); break;
            case SEARCH: status = "Αναζήτηση ξεκίνησε"; qIdx = 0; qFollowed = 0; noRows = 0; post(500, this::searchStartQuery); break;
            default: break;
        }
    }

    public void stop(String msg) {
        runToken++;
        mode = Mode.IDLE;
        hideStop();
        status = msg;
    }

    private void finish(String msg) {
        stop(msg);
    }

    // ---------------------------------------------------------------- stop button overlay

    private void showStop() {
        if (stopBtn != null) return;
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            stopBtn = new Button(this);
            stopBtn.setText("ΣΤΟΠ");
            stopBtn.setTextColor(0xFFFFFFFF);
            stopBtn.setBackgroundColor(0xCCD32F2F);
            stopBtn.setOnClickListener(v -> stop("Σταμάτησε με το κουμπί ΣΤΟΠ"));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.START | Gravity.TOP;
            lp.x = 0;
            lp.y = (int) (screenH() * 0.16f); // πάνω αριστερά, μακριά από τα σημεία που πατάει η εφαρμογή
            wm.addView(stopBtn, lp);
        } catch (Exception e) {
            stopBtn = null;
        }
    }

    private void hideStop() {
        if (stopBtn == null) return;
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            wm.removeView(stopBtn);
        } catch (Exception ignored) { }
        stopBtn = null;
    }

    // ---------------------------------------------------------------- gestures

    private float screenW() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.widthPixels;
    }

    private float screenH() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.heightPixels;
    }

    private void tapTwice() {
        float x = screenW() / 2f + (rnd.nextInt(120) - 60);
        float y = screenH() * 0.45f + (rnd.nextInt(160) - 80);
        Path p1 = new Path();
        p1.moveTo(x, y);
        Path p2 = new Path();
        p2.moveTo(x + 2, y + 2);
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(new GestureDescription.StrokeDescription(p1, 0, 40));
        b.addStroke(new GestureDescription.StrokeDescription(p2, 120 + rnd.nextInt(40), 40));
        dispatchGesture(b.build(), null, null);
    }

    private void swipe(float x1, float y1, float x2, float y2, long dur, final Runnable after) {
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, dur)).build();
        boolean ok = dispatchGesture(g, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription d) { if (after != null) after.run(); }
            @Override public void onCancelled(GestureDescription d) { if (after != null) after.run(); }
        }, null);
        if (!ok && after != null) after.run();
    }

    private void swipeNextVideo(Runnable after) {
        float w = screenW(), hh = screenH();
        float x = w * (0.42f + rnd.nextFloat() * 0.16f);
        float y1 = hh * (0.72f + rnd.nextFloat() * 0.06f);
        float y2 = hh * (0.28f + rnd.nextFloat() * 0.06f);
        swipe(x, y1, x, y2, 220 + rnd.nextInt(200), after);
    }

    // ---------------------------------------------------------------- helpers

    private AccessibilityNodeInfo tiktokRoot() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        CharSequence pkg = root.getPackageName();
        if (pkg != null && TIKTOK.contains(pkg.toString())) return root;
        return null;
    }

    private Set<String> labels(String key, String def) {
        String s = Limits.getStr(this, key, def);
        Set<String> out = new HashSet<>();
        for (String part : s.split(",")) {
            String t = part.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static String labelOf(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        if (t == null || t.length() == 0) t = n.getContentDescription();
        if (t == null) return null;
        return t.toString().trim().toLowerCase(Locale.ROOT);
    }

    private static class Row {
        AccessibilityNodeInfo button;
        String label;
        String id;
    }

    private List<Row> findRows(AccessibilityNodeInfo root, Set<String> all) {
        List<Row> out = new ArrayList<>();
        collect(root, out, all, 0);
        return out;
    }

    private void collect(AccessibilityNodeInfo n, List<Row> out, Set<String> all, int depth) {
        if (n == null || depth > 45) return;
        String lbl = labelOf(n);
        if (lbl != null && all.contains(lbl) && n.isVisibleToUser()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            // κουμπί της γραμμής: δεξιά πλευρά της οθόνης
            if (r.centerX() > screenW() * 0.6f) {
                Row row = new Row();
                row.button = n;
                row.label = lbl;
                row.id = rowId(n, lbl);
                out.add(row);
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out, all, depth + 1);
    }

    private String rowId(AccessibilityNodeInfo btn, String lbl) {
        AccessibilityNodeInfo p = btn.getParent();
        for (int up = 0; up < 4 && p != null; up++) {
            List<String> ts = new ArrayList<>();
            texts(p, lbl, ts, 0);
            if (!ts.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (String t : ts) { if (sb.length() > 0) sb.append(" | "); sb.append(t); }
                return sb.toString();
            }
            p = p.getParent();
        }
        Rect r = new Rect();
        btn.getBoundsInScreen(r);
        return "?" + r.top;
    }

    private void texts(AccessibilityNodeInfo n, String skipLabel, List<String> out, int depth) {
        if (n == null || depth > 8 || out.size() >= 3) return;
        CharSequence t = n.getText();
        if (t != null && t.length() > 0) {
            String s = t.toString().trim();
            if (!s.isEmpty() && !s.toLowerCase(Locale.ROOT).equals(skipLabel)) out.add(s);
        }
        for (int i = 0; i < n.getChildCount(); i++) texts(n.getChild(i), skipLabel, out, depth + 1);
    }

    private boolean clickNode(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 4 && cur != null; i++) {
            if (cur.isClickable()) return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            cur = cur.getParent();
        }
        return false;
    }

    private AccessibilityNodeInfo bestScrollable;
    private int bestArea;

    private void scanScrollable(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 45) return;
        if (n.isScrollable() && n.isVisibleToUser() && supportsScrollDown(n)) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            int area = Math.max(0, r.width()) * Math.max(0, r.height());
            if (area > bestArea) { bestArea = area; bestScrollable = n; }
        }
        for (int i = 0; i < n.getChildCount(); i++) scanScrollable(n.getChild(i), depth + 1);
    }

    // Μόνο κάθετες λίστες (όχι οι καρτέλες που αλλάζουν με σάρωση πλάγια)
    private boolean supportsScrollDown(AccessibilityNodeInfo n) {
        int down = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId();
        for (AccessibilityNodeInfo.AccessibilityAction a : n.getActionList()) {
            if (a.getId() == down) return true;
        }
        return false;
    }

    private int videosSinceBreak = 0;
    private int sinceFollow = 0;
    private int followEvery = 6;
    private boolean followNext = false;
    private int followMisses = 0;
    private int sinceVisit = 0;
    private int videoCycle = 0;
    private int visitEvery = 12;
    private boolean visitNext = false;
    private int breakAt = 50;
    private boolean useGesture = false;

    private void scrollListDown(AccessibilityNodeInfo root) {
        if (!useGesture) {
            bestScrollable = null;
            bestArea = 0;
            scanScrollable(root, 0);
            if (bestScrollable != null && bestScrollable.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId())) return;
        }
        float w = screenW(), hh = screenH();
        swipe(w * 0.5f, hh * 0.78f, w * 0.5f, hh * 0.32f, 450, null);
    }

    private void clickConfirmIfAny() {
        AccessibilityNodeInfo root = tiktokRoot();
        if (root == null) return;
        Set<String> conf = labels("lbl_confirm", DEF_CONFIRM);
        AccessibilityNodeInfo hit = findByLabel(root, conf, 0);
        if (hit != null) clickNode(hit);
    }

    private AccessibilityNodeInfo findByLabel(AccessibilityNodeInfo n, Set<String> set, int depth) {
        if (n == null || depth > 45) return null;
        String l = labelOf(n);
        if (l != null && set.contains(l) && n.isVisibleToUser()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findByLabel(n.getChild(i), set, depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    // ---------------------------------------------------------------- Like & scroll

    // Κάθε πόσα βίντεο θα γίνεται follow (τυχαίο ανάμεσα σε min και max). max = 0 σημαίνει καθόλου follow.
    private int nextFollowGap() {
        int min = Math.max(1, Limits.getInt(this, "fgap_min", 3));
        int max = Limits.getInt(this, "fgap_max", 10);
        if (max <= 0) return Integer.MAX_VALUE;
        if (max < min) max = min;
        return min + rnd.nextInt(max - min + 1);
    }

    private boolean isFeedFollowLabel(String l) {
        if (labels("lbl_follow", DEF_FOLLOW).contains(l)) return true;
        return l.startsWith("follow ") || l.startsWith("ακολούθηση ");
    }

    private AccessibilityNodeInfo findFeedFollow(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 45) return null;
        String l = labelOf(n);
        if (l != null && n.isVisibleToUser() && isFeedFollowLabel(l)) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.centerX() > screenW() * 0.7f) return n; // η δεξιά στήλη του βίντεο
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findFeedFollow(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    private boolean tryFollowInFeed() {
        AccessibilityNodeInfo root = tiktokRoot();
        if (root == null) return false;
        AccessibilityNodeInfo n = findFeedFollow(root, 0);
        return n != null && clickNode(n);
    }

    // ---------------------------------------------------------------- επίσκεψη προφίλ

    // Live: μικρή ετικέτα με "live"/"ζωντανά" κάτω από τη μπάρα των tabs (οι περιγραφές βίντεο είναι μακρύτερες)
    private boolean isLiveNode(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 45) return false;
        String l = labelOf(n);
        if (l != null && l.length() <= 22 && n.isVisibleToUser()
                && (l.contains("live") || l.contains("ζωντανά") || l.contains("ζωντανή"))) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.centerY() > screenH() * 0.12f) return true;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            if (isLiveNode(n.getChild(i), depth + 1)) return true;
        }
        return false;
    }

    private boolean isLive() {
        AccessibilityNodeInfo r = tiktokRoot();
        return r != null && isLiveNode(r, 0);
    }

    private boolean visitAbort = false;
    private int liveStreak = 0;

    private int nextVisitGap() {
        int min = Math.max(1, Limits.getInt(this, "visit_min", 10));
        int max = Limits.getInt(this, "visit_max", 15);
        if (max <= 0) return Integer.MAX_VALUE;
        if (max < min) max = min;
        return min + rnd.nextInt(max - min + 1);
    }

    private static class Step {
        final long delay; final Runnable r;
        Step(long d, Runnable r) { this.delay = d; this.r = r; }
    }

    private void runSeq(final List<Step> steps, final int i, final Runnable done) {
        if (i >= steps.size()) { if (done != null) done.run(); return; }
        final Step s = steps.get(i);
        post(visitAbort ? 200 : s.delay, () -> {
            if (!visitAbort) {
                try { s.r.run(); } catch (Throwable t) { snap("ΣΦΑΛΜΑ στο βήμα " + i + ": " + t); }
            }
            runSeq(steps, i + 1, done);
        });
    }

    private void tapAt(float x, float y) {
        Path p = new Path();
        p.moveTo(x, y);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 50)).build();
        dispatchGesture(g, null, null);
    }

    private AccessibilityNodeInfo findRight(AccessibilityNodeInfo n, String[] words, int depth) {
        if (n == null || depth > 45) return null;
        String l = labelOf(n);
        if (l != null && n.isVisibleToUser()) {
            for (String w : words) {
                if (l.contains(w)) {
                    Rect r = new Rect();
                    n.getBoundsInScreen(r);
                    if (r.centerX() > screenW() * 0.7f) return n;
                }
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findRight(n.getChild(i), words, depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 45) return null;
        if (n.isEditable() && n.isVisibleToUser()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findEditable(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    private AccessibilityNodeInfo findAnyLabel(AccessibilityNodeInfo n, String[] exact, int depth) {
        if (n == null || depth > 45) return null;
        String l = labelOf(n);
        if (l != null && n.isVisibleToUser()) {
            for (String w : exact) if (l.equals(w)) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findAnyLabel(n.getChild(i), exact, depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    private void collectThumbs(AccessibilityNodeInfo n, List<Rect> out, int depth) {
        if (n == null || depth > 45) return;
        if (n.isClickable() && n.isVisibleToUser()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.width() > screenW() * 0.27f && r.width() < screenW() * 0.42f
                    && r.height() > r.width() * 0.9f && r.centerY() > screenH() * 0.45f) out.add(r);
        }
        for (int i = 0; i < n.getChildCount(); i++) collectThumbs(n.getChild(i), out, depth + 1);
    }

    private Rect firstGridCount(AccessibilityNodeInfo root) {
        List<Rect> out = new ArrayList<>();
        countWalk(root, out, 0);
        Rect best = null;
        for (Rect r : out) {
            if (best == null || r.top < best.top - 20 || (Math.abs(r.top - best.top) <= 20 && r.left < best.left)) best = r;
        }
        return best;
    }

    private void countWalk(AccessibilityNodeInfo n, List<Rect> out, int depth) {
        if (n == null || depth > 45) return;
        CharSequence t = n.getText();
        if (t != null && n.isVisibleToUser() && t.toString().trim().matches("[0-9][0-9.,]*[KkMm]?")) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.centerY() > screenH() * 0.5f && r.centerY() < screenH() * 0.9f) out.add(r);
        }
        for (int i = 0; i < n.getChildCount(); i++) countWalk(n.getChild(i), out, depth + 1);
    }

    private void likeInProfile() {
        if (Limits.dayAllowed(this, "like") && Limits.hourAllowed(this, "like")) {
            tapTwice();
            Limits.inc(this, "like");
            doneThisRun++;
        }
    }

    // Υπογραφή της αρχικής: οι ετικέτες της πάνω και κάτω μπάρας (μαθαίνεται πριν την επίσκεψη, δεν μαντεύουμε ονόματα)
    private Set<String> barLabels() {
        Set<String> out = new HashSet<>();
        AccessibilityNodeInfo r = tiktokRoot();
        if (r != null) barWalk(r, out, 0);
        return out;
    }

    private void barWalk(AccessibilityNodeInfo n, Set<String> out, int depth) {
        if (n == null || depth > 45) return;
        String l = labelOf(n);
        if (l != null && l.length() <= 24 && n.isVisibleToUser()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.centerY() > screenH() * 0.92f || r.centerY() < screenH() * 0.10f) out.add(l);
        }
        for (int i = 0; i < n.getChildCount(); i++) barWalk(n.getChild(i), out, depth + 1);
    }

    private Set<String> homeSig = new HashSet<>();

    private boolean isHomeFeed() {
        if (tiktokRoot() == null) return false;
        if (homeSig.size() < 2) return false;
        Set<String> cur = barLabels();
        int same = 0;
        for (String l : homeSig) if (cur.contains(l)) same++;
        return same >= Math.max(1, homeSig.size() / 2);
    }

    private final StringBuilder trace = new StringBuilder();

    /** Καταγράφει τι φαίνεται στην οθόνη (ετικέτες + θέση), για να βλέπω τι πήγε στραβά. */
    private void snap(String tag) {
        try {
            StringBuilder sb = new StringBuilder("\n=== ").append(tag).append(" ===\n");
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r == null) sb.append("(καμία οθόνη)\n");
            else {
                sb.append("package=").append(r.getPackageName()).append('\n');
                snapWalk(r, sb, 0, new int[]{0});
            }
            trace.append(sb);
            if (trace.length() > 60000) trace.delete(0, trace.length() - 60000);
            lastDump = trace.toString();
            saveFile("trace.txt", lastDump);
        } catch (Throwable ignored) { }
    }

    private void snapWalk(AccessibilityNodeInfo n, StringBuilder sb, int depth, int[] cnt) {
        if (n == null || depth > 45 || cnt[0] > 90) return;
        if (n.isVisibleToUser()) {
            String t = n.getText() == null ? "" : n.getText().toString();
            String d = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
            if (t.length() > 40) t = t.substring(0, 40);
            if (d.length() > 40) d = d.substring(0, 40);
            if (!t.isEmpty() || !d.isEmpty() || n.isEditable()) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                String cls = n.getClassName() == null ? "?" : n.getClassName().toString();
                cls = cls.substring(cls.lastIndexOf('.') + 1);
                sb.append(cls).append(n.isClickable() ? " CLICK" : "").append(n.isEditable() ? " EDIT" : "")
                        .append(t.isEmpty() ? "" : " t=\"" + t + "\"").append(d.isEmpty() ? "" : " d=\"" + d + "\"")
                        .append(" [").append(r.left).append(',').append(r.top).append(',').append(r.right).append(',').append(r.bottom).append("]\n");
                cnt[0]++;
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) snapWalk(n.getChild(i), sb, depth + 1, cnt);
    }

    /** Πατάει «πίσω» μέχρι να δει ότι γύρισε στην αρχική ροή· αν δεν τα καταφέρει, σταματά αντί να κατεβαίνει μέσα στον λογαριασμό. */
    /** Πατάει το κουμπί «Back» πάνω αριστερά αν υπάρχει, αλλιώς το γενικό «πίσω». */
    private void goBack() {
        try {
            AccessibilityNodeInfo r = tiktokRoot();
            AccessibilityNodeInfo bk = r == null ? null : findBackButton(r, 0);
            if (bk != null && clickNode(bk)) return;
        } catch (Throwable ignored) { }
        performGlobalAction(GLOBAL_ACTION_BACK);
    }

    private AccessibilityNodeInfo findBackButton(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 45) return null;
        String l = labelOf(n);
        if (l != null && n.isVisibleToUser() && n.isClickable() && (l.equals("back") || l.equals("πίσω"))) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.centerX() < screenW() * 0.3f && r.centerY() < screenH() * 0.2f) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findBackButton(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    private void exitToFeed(final int tries, final Runnable done) {
        post(tries == 0 ? 900 : 1200, () -> {
            snap("έξοδος, προσπάθεια " + tries);
            if (tiktokRoot() == null) { // στιγμιαία δεν φαίνεται οθόνη: περίμενε και ξαναδές, μην θεωρήσεις ότι τελείωσε
                if (tries >= 6) {
                    stop("Σταμάτησα: το TikTok δεν απαντά μετά την επίσκεψη προφίλ.");
                } else {
                    exitToFeed(tries + 1, done);
                }
                return;
            }
            boolean home = homeSig.size() >= 2 ? isHomeFeed() : tries >= 2; // χωρίς υπογραφή: 2 «πίσω» όπως πριν
            if (home) {
                status = "Γύρισα στη ροή · " + Limits.summary(this);
                done.run();
            } else if (tries >= 5) {
                lastResult = "Σταμάτησα στην έξοδο από προφίλ. Υπογραφή αρχικής: " + homeSig + " · τώρα βλέπω: " + barLabels();
                stop("Σταμάτησα: δεν κατάφερα να γυρίσω στην αρχική ροή μετά την επίσκεψη προφίλ. (Αποτέλεσμα ελέγχου → βλέπε πιο κάτω· πάτα Αντιγραφή dump)");
            } else {
                goBack();
                exitToFeed(tries + 1, done);
            }
        });
    }

    /** Μπαίνει στο προφίλ του δημιουργού του βίντεο, γρήγορα like σε 4 βίντεο, και γυρνάει πίσω. */
    private void visitProfile(final Runnable done) {
        AccessibilityNodeInfo root = tiktokRoot();
        if (root == null) { post(3000, done); return; }
        float tx = -1, ty = -1;
        AccessibilityNodeInfo av = findRight(root, new String[]{"profile", "προφίλ"}, 0);
        Rect r = new Rect();
        if (av != null) {
            av.getBoundsInScreen(r);
            tx = r.centerX(); ty = r.centerY();
        } else {
            AccessibilityNodeInfo f = findFeedFollow(root, 0);
            if (f != null) {
                f.getBoundsInScreen(r);
                tx = r.centerX(); ty = r.centerY() - screenH() * 0.045f; // η φωτογραφία είναι ακριβώς πάνω από το «+»
            }
        }
        if (tx < 0) {
            status = "Δεν βρήκα τη φωτογραφία του δημιουργού (παραλείπω την επίσκεψη προφίλ)";
            post(1500, done);
            return;
        }
        final float fx = tx, fy = ty;
        visitAbort = false;
        homeSig = barLabels();
        trace.setLength(0);
        snap("αρχική πριν την επίσκεψη (υπογραφή: " + homeSig + ")");
        final int likes = 4; // ακριβώς 4 βίντεο, like σε όλα
        status = "Επίσκεψη στο προφίλ του δημιουργού";
        List<Step> st = new ArrayList<>();
        st.add(new Step(600, () -> tapAt(fx, fy)));
        st.add(new Step(1500, () -> {
            snap("μετά το πάτημα στη φωτογραφία δημιουργού");
            if (isLive()) { // μπήκαμε σε live: πίσω και τέλος επίσκεψης
                visitAbort = true;
                status = "Ήταν live, βγαίνω";
                performGlobalAction(GLOBAL_ACTION_BACK);
            }
        }));
        st.add(new Step(600, () -> {
            AccessibilityNodeInfo r2 = tiktokRoot();
            Rect cnt = r2 == null ? null : firstGridCount(r2);
            if (cnt != null) {
                snap("προφίλ: πατάω πάνω από τον πρώτο αριθμό προβολών " + cnt.toShortString());
                tapAt(Math.max(cnt.centerX(), screenW() * 0.3f), Math.max(screenH() * 0.5f, cnt.top - 250));
            } else {
                snap("προφίλ: ΔΕΝ βρήκα αριθμούς προβολών, πατάω εκτίμηση");
                tapAt(screenW() * 0.30f, screenH() * 0.58f);
            }
        }));
        for (int i = 1; i <= likes; i++) {
            final int idx = i;
            st.add(new Step(i == 1 ? 1500 : 500 + rnd.nextInt(400), () -> {
                if (isLive()) { // έφτασε σε live μέσα στη λίστα: έξοδος
                    visitAbort = true;
                    status = "Βρέθηκε live, βγαίνω";
                    performGlobalAction(GLOBAL_ACTION_BACK);
                    performGlobalAction(GLOBAL_ACTION_BACK);
                    return;
                }
                snap("βίντεο " + idx + " στο προφίλ");
                likeInProfile();
            }));
            if (i < likes) st.add(new Step(700 + rnd.nextInt(300), () -> swipeNextVideo(null)));
        }
        runSeq(st, 0, () -> exitToFeed(0, done));
    }

    private void likeScrollTick() {
        if (tiktokRoot() == null) {
            status = "Άνοιξε το TikTok σε βίντεο (περιμένω)";
            post(3000, this::likeScrollTick);
            return;
        }
        if (isLive()) {
            liveStreak++;
            status = "Είναι live — το προσπερνάω (δεν μπαίνω)";
            if (liveStreak >= 4) { // κόλλησε σε ροή από live: βγες
                liveStreak = 0;
                performGlobalAction(GLOBAL_ACTION_BACK);
                post(2000, this::likeScrollTick);
                return;
            }
            post(700 + rnd.nextInt(500), () -> swipeNextVideo(() -> post(900, this::likeScrollTick)));
            return;
        }
        liveStreak = 0;
        if (visitNext) {
            visitNext = false;
            visitEvery = nextVisitGap();
            visitProfile(this::likeScrollTick);
            return;
        }
        // Ρυθμός: 4 γρήγορα βίντεο (~2 δευτ.) και στο 5ο στάση 5-7 δευτ. (μερικές φορές ~10)
        boolean slowOne = (videoCycle % 5) == 4;
        long watch;
        if (slowOne) {
            watch = 5000 + rnd.nextInt(2000);
            if (rnd.nextInt(100) < 20) watch = 9500 + rnd.nextInt(1500);
        } else {
            watch = 1900 + rnd.nextInt(700);
        }
        boolean wantLike = rnd.nextInt(100) < Limits.getInt(this, "like_pct", 30)
                && Limits.dayAllowed(this, "like") && Limits.hourAllowed(this, "like");
        if (wantLike) {
            long t = slowOne ? 2500 + rnd.nextInt(1500) : 700 + rnd.nextInt(500);
            post(t, () -> {
                tapTwice();
                Limits.inc(this, "like");
                doneThisRun++;
            });
        }
        boolean doFollow = followNext;
        followNext = false;
        if (doFollow && watch < 4500) watch = 4500 + rnd.nextInt(1500);
        if (doFollow && Limits.dayAllowed(this, "follow") && Limits.hourAllowed(this, "follow")) {
            long tf = 1500 + rnd.nextInt(1500);
            post(tf, () -> {
                if (tryFollowInFeed()) {
                    Limits.inc(this, "follow");
                    doneThisRun++;
                    followMisses = 0;
                    status = "Έκανα follow στον δημιουργό του βίντεο · " + Limits.summary(this);
                } else {
                    followMisses++;
                    status = "Δεν βρήκα το κουμπί Follow στο βίντεο (" + followMisses
                            + "). Αν επαναλαμβάνεται, πάτα Dump οθόνης ενώ βλέπεις βίντεο.";
                }
            });
        }
        status = "Like & scroll: βλέπω βίντεο " + (watch / 1000) + " δευτ. · " + Limits.summary(this);
        post(watch, () -> swipeNextVideo(() -> {
            videosSinceBreak++;
            videoCycle++;
            sinceFollow++;
            sinceVisit++;
            if (sinceVisit >= visitEvery) {
                sinceVisit = 0;
                visitNext = true;
            }
            if (sinceFollow >= followEvery) {
                sinceFollow = 0;
                followNext = true;
                followEvery = nextFollowGap();
            }
            if (videosSinceBreak >= breakAt) {
                videosSinceBreak = 0;
                breakAt = 40 + rnd.nextInt(41);
                long pause = 30000 + rnd.nextInt(60000);
                status = "Μικρή παύση " + (pause / 1000) + " δευτ. · " + Limits.summary(this);
                post(pause, this::likeScrollTick);
            } else {
                post(200 + rnd.nextInt(250), this::likeScrollTick);
            }
        }));
    }

    // ---------------------------------------------------------------- Scan (read-only)

    private void scanTick() {
        AccessibilityNodeInfo root = tiktokRoot();
        if (root == null) {
            status = "Άνοιξε το TikTok → Προφίλ → Following (περιμένω)";
            post(3000, this::scanTick);
            return;
        }
        Set<String> mutual = labels("lbl_mutual", DEF_MUTUAL);
        Set<String> following = labels("lbl_following", DEF_FOLLOWING);
        Set<String> all = new HashSet<>(mutual);
        all.addAll(following);
        List<Row> rows = findRows(root, all);
        if (rows.isEmpty() && seenMutual.isEmpty() && seenNotMutual.isEmpty()) {
            status = "Δεν βλέπω λίστα Following. Πήγαινε Προφίλ → Following.";
            post(3000, this::scanTick);
            return;
        }
        int before = seenMutual.size() + seenNotMutual.size();
        for (Row r : rows) {
            if (mutual.contains(r.label)) seenMutual.add(r.id);
            else seenNotMutual.add(r.id);
        }
        int after = seenMutual.size() + seenNotMutual.size();
        if (after == before) { idleRounds++; useGesture = !useGesture; } else { idleRounds = 0; }
        status = "Έλεγχος: " + after + " λογαριασμοί · δεν σε ακολουθούν πίσω: " + seenNotMutual.size();
        if (idleRounds >= 7) {
            StringBuilder sb = new StringBuilder();
            sb.append("Σε ακολουθούν πίσω: ").append(seenMutual.size()).append('\n');
            sb.append("ΔΕΝ σε ακολουθούν πίσω: ").append(seenNotMutual.size()).append("\n\n");
            for (String s : seenNotMutual) sb.append("- ").append(s).append('\n');
            lastResult = sb.toString();
            saveFile("followback.txt", lastResult);
            finish("Ο έλεγχος τελείωσε. Δες το αποτέλεσμα στην εφαρμογή.");
            return;
        }
        scrollListDown(root);
        post(1600 + rnd.nextInt(700), this::scanTick);
    }

    // ---------------------------------------------------------------- Unfollow / Follow

    private void unfollowTick() {
        listActionTick("unfollow", "lbl_following", DEF_FOLLOWING, true, this::unfollowTick);
    }

    // ---------------------------------------------------------------- Αναζήτηση + follow

    private int qIdx = 0;
    private int qFollowed = 0;
    private int noRows = 0;

    private List<String> queries() {
        List<String> out = new ArrayList<>();
        String s = Limits.getStr(this, "search_queries", "");
        if (s == null) return out;
        for (String p : s.split("\\r?\\n")) {
            String t = p.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private void searchNextQuery() {
        qIdx++;
        qFollowed = 0;
        idleRounds = 0;
        post(2500, this::searchStartQuery);
    }

    private AccessibilityNodeInfo findSubmit(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 45) return null;
        String l = labelOf(n);
        if (l != null && n.isVisibleToUser() && !n.isEditable() && (l.equals("search") || l.equals("αναζήτηση"))) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.centerX() > screenW() * 0.5f && r.centerY() < screenH() * 0.25f) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findSubmit(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    private void searchStartQuery() {
        final List<String> qs = queries();
        if (qs.isEmpty()) { finish("Δεν έγραψες λέξεις αναζήτησης (βάλε μία ανά γραμμή)."); return; }
        if (qIdx >= qs.size()) { finish("Τέλος αναζητήσεων. Έγιναν " + doneThisRun + " follow."); return; }
        if (!Limits.dayAllowed(this, "follow")) { finish("Έφτασες το ημερήσιο όριο follow. Έγιναν " + doneThisRun + "."); return; }
        if (tiktokRoot() == null) { status = "Άνοιξε το TikTok (περιμένω)"; post(3000, this::searchStartQuery); return; }
        final String q = qs.get(qIdx);
        status = "Αναζήτηση " + (qIdx + 1) + "/" + qs.size() + ": «" + q + "»";
        if (qIdx == 0) { trace.setLength(0); }
        List<Step> st = new ArrayList<>();
        st.add(new Step(400, () -> {
            AccessibilityNodeInfo r = tiktokRoot();
            if (r != null && findEditable(r, 0) == null) {
                AccessibilityNodeInfo s = findAnyLabel(r, new String[]{"search", "αναζήτηση"}, 0);
                if (s != null) clickNode(s);
            }
        }));
        st.add(new Step(2200, () -> {
            snap("σελίδα αναζήτησης");
            AccessibilityNodeInfo r = tiktokRoot();
            AccessibilityNodeInfo ed = r == null ? null : findEditable(r, 0);
            if (ed == null) { status = "Δεν βρήκα το πεδίο αναζήτησης (στείλε dump)"; return; }
            ed.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            android.os.Bundle args = new android.os.Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, q);
            ed.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        }));
        st.add(new Step(1000, () -> {
            AccessibilityNodeInfo r = tiktokRoot();
            AccessibilityNodeInfo sb = r == null ? null : findSubmit(r, 0);
            boolean ok = sb != null && clickNode(sb);
            if (!ok && r != null) {
                AccessibilityNodeInfo ed = findEditable(r, 0);
                if (ed != null) ed.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
            }
        }));
        st.add(new Step(3000, () -> snap("αποτελέσματα αναζήτησης")));
        st.add(new Step(300, () -> {
            AccessibilityNodeInfo r = tiktokRoot();
            AccessibilityNodeInfo tab = r == null ? null : findAnyLabel(r,
                    new String[]{"users", "accounts", "people", "χρήστες", "λογαριασμοί", "άτομα", "άνθρωποι"}, 0);
            if (tab != null) clickNode(tab); else status = "Δεν βρήκα την καρτέλα Χρηστών (στείλε dump)";
        }));
        st.add(new Step(2500, () -> snap("καρτέλα χρηστών")));
        runSeq(st, 0, this::searchFollowTick);
    }

    private void searchFollowTick() {
        listActionTick("follow", "lbl_follow", DEF_FOLLOW, false, this::searchFollowTick);
    }

    private void followTick() {
        listActionTick("follow", "lbl_follow", DEF_FOLLOW, false, this::followTick);
    }

    private void listActionTick(final String kind, String lblKey, String lblDef,
                                final boolean confirm, final Runnable again) {
        if (!Limits.dayAllowed(this, kind)) {
            finish("Έφτασες το ημερήσιο όριο (" + Limits.dayCap(this, kind) + "). Έγιναν " + doneThisRun + ".");
            return;
        }
        if (!Limits.hourAllowed(this, kind)) {
            status = "Περιμένω το όριο της ώρας (" + Limits.hourCap(kind) + "/ώρα)… " + Limits.summary(this);
            post(5 * 60 * 1000L, again);
            return;
        }
        AccessibilityNodeInfo root = tiktokRoot();
        if (root == null) {
            status = "Άνοιξε το TikTok στη λίστα (περιμένω)";
            post(3000, again);
            return;
        }
        Set<String> target = labels(lblKey, lblDef);
        // στο unfollow ΔΕΝ πειράζουμε όσους είναι αμοιβαίοι: έχουν άλλο label, άρα δεν ταιριάζουν
        List<Row> rows = findRows(root, target);
        Row pick = null;
        for (Row r : rows) {
            if (!processed.contains(r.id)) { pick = r; break; }
        }
        if (pick != null) {
            idleRounds = 0;
            processed.add(pick.id);
            boolean ok = clickNode(pick.button);
            if (!ok) { post(500, again); return; }
            post(1200, () -> {
                if (confirm) clickConfirmIfAny();
                Limits.inc(this, kind);
                doneThisRun++;
                long wait = 25000 + rnd.nextInt(45000);
                status = (kind.equals("unfollow") ? "Unfollow" : "Follow") + " #" + doneThisRun
                        + " έγινε. Επόμενο σε " + (wait / 1000) + " δευτ. · " + Limits.summary(this);
                if (mode == Mode.SEARCH) {
                    qFollowed++;
                    noRows = 0;
                    if (qFollowed >= Math.max(1, Limits.getInt(this, "search_per_query", 5))) {
                        post(wait, this::searchNextQuery);
                        return;
                    }
                }
                post(wait, again);
            });
        } else {
            idleRounds++;
            useGesture = !useGesture;
            if (mode == Mode.SEARCH && rows.isEmpty()) {
                noRows++;
                if (noRows >= 4) { noRows = 0; snap("δεν βρέθηκαν κουμπιά Follow στα αποτελέσματα"); searchNextQuery(); return; }
            }
            if (rows.isEmpty() && processed.isEmpty() && mode != Mode.SEARCH) {
                status = "Δεν βλέπω κατάλληλα κουμπιά. Άνοιξε τη σωστή λίστα.";
                post(3000, again);
                return;
            }
            if (idleRounds >= 7) {
                if (mode == Mode.SEARCH) { searchNextQuery(); return; }
                finish("Τέλος λίστας. Έγιναν " + doneThisRun + ".");
                return;
            }
            scrollListDown(root);
            post(1800 + rnd.nextInt(1000), again);
        }
    }

    // ---------------------------------------------------------------- dump (για διάγνωση)

    public void dumpAfter(long ms) {
        status = "Dump σε " + (ms / 1000) + " δευτ. — πήγαινε στην οθόνη του TikTok που θέλεις";
        h.postDelayed(() -> {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            StringBuilder sb = new StringBuilder();
            if (root == null) {
                sb.append("(καμία οθόνη)");
            } else {
                sb.append("package=").append(root.getPackageName()).append('\n');
                dumpNode(root, sb, 0);
            }
            String s = sb.toString();
            if (s.length() > 60000) s = s.substring(0, 60000);
            lastDump = s;
            saveFile("dump.txt", s);
            status = "Το dump έγινε (" + s.length() + " χαρακτήρες). Πάτα «Αντιγραφή dump».";
        }, ms);
    }

    private void dumpNode(AccessibilityNodeInfo n, StringBuilder sb, int depth) {
        if (n == null || depth > 40) return;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        for (int i = 0; i < depth; i++) sb.append(' ');
        String cls = n.getClassName() == null ? "?" : n.getClassName().toString();
        cls = cls.substring(cls.lastIndexOf('.') + 1);
        sb.append(cls);
        if (n.getText() != null) sb.append(" t=\"").append(n.getText()).append('"');
        if (n.getContentDescription() != null) sb.append(" d=\"").append(n.getContentDescription()).append('"');
        if (n.getViewIdResourceName() != null) sb.append(" id=").append(n.getViewIdResourceName());
        if (n.isClickable()) sb.append(" CLICK");
        if (n.isScrollable()) sb.append(" SCROLL");
        sb.append(" [").append(r.left).append(',').append(r.top).append(',').append(r.right).append(',').append(r.bottom).append("]\n");
        for (int i = 0; i < n.getChildCount(); i++) dumpNode(n.getChild(i), sb, depth + 1);
    }

    private void saveFile(String name, String content) {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) return;
            FileWriter w = new FileWriter(new File(dir, name));
            w.write(content);
            w.close();
        } catch (Exception ignored) { }
    }
}
