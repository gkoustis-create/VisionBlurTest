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

    public enum Mode { IDLE, LIKE_SCROLL, SCAN, UNFOLLOW, FOLLOW }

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
        showStop();
        switch (m) {
            case LIKE_SCROLL: status = "Like & scroll ξεκίνησε"; post(500, this::likeScrollTick); break;
            case SCAN: status = "Έλεγχος λίστας ξεκίνησε"; post(500, this::scanTick); break;
            case UNFOLLOW: status = "Unfollow ξεκίνησε"; post(500, this::unfollowTick); break;
            case FOLLOW: status = "Follow ξεκίνησε"; post(500, this::followTick); break;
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
            lp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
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

    private void likeScrollTick() {
        if (tiktokRoot() == null) {
            status = "Άνοιξε το TikTok σε βίντεο (περιμένω)";
            post(3000, this::likeScrollTick);
            return;
        }
        // Πιο γρήγορα: συνήθως 3-9 δευτ., και κάθε τόσο ένα βίντεο που το βλέπει περισσότερο
        long watch = 3000 + rnd.nextInt(6000);
        if (rnd.nextInt(100) < 12) watch = 12000 + rnd.nextInt(13000);
        boolean wantLike = rnd.nextInt(100) < Limits.getInt(this, "like_pct", 30)
                && Limits.dayAllowed(this, "like") && Limits.hourAllowed(this, "like");
        if (wantLike) {
            long t = 1000 + (long) (rnd.nextDouble() * Math.max(800, watch * 0.6 - 1000));
            post(t, () -> {
                tapTwice();
                Limits.inc(this, "like");
                doneThisRun++;
            });
        }
        boolean doFollow = followNext;
        followNext = false;
        if (doFollow && watch < 6000) watch = 6000 + rnd.nextInt(2000);
        if (doFollow && Limits.dayAllowed(this, "follow") && Limits.hourAllowed(this, "follow")) {
            long tf = 2500 + rnd.nextInt(2500);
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
            sinceFollow++;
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
                post(300 + rnd.nextInt(400), this::likeScrollTick);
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
                post(wait, again);
            });
        } else {
            idleRounds++;
            useGesture = !useGesture;
            if (rows.isEmpty() && processed.isEmpty()) {
                status = "Δεν βλέπω κατάλληλα κουμπιά. Άνοιξε τη σωστή λίστα.";
                post(3000, again);
                return;
            }
            if (idleRounds >= 7) {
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
