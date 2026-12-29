package gr.gkoustis.voicescroll;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public class MainActivity extends Activity {
    private static final int BG = 0xFF101418, CARD = 0xFF1B2229, ACC = 0xFF2EC4A6, RED = 0xFFE5484D, DIM = 0xFF9BA7B0;
    private static final Commands.Cmd[] ALL = {Commands.Cmd.NEXT, Commands.Cmd.MOVE, Commands.Cmd.STOP, Commands.Cmd.LIKE};
    /** Μόνο όσες λέξεις δεν έχει μάθει ακόμα. */
    private Commands.Cmd[] ORDER = ALL;
    private static final int TIMES = 3;

    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private Mic mic;                  // μόνο για την εκμάθηση
    private Store.Voice learning;
    private int step, count, fails;
    private long okAt;
    /** Αν δεν σε πιάνει για 7 δευτερόλεπτα, δοκιμάζει άλλη είσοδο μικροφώνου. */
    private final Runnable tryOther = new Runnable() {
        @Override public void run() {
            if (mic == null) return;
            mic.nextSource();
            if (feedback != null) feedback.setText("Δοκιμάζω άλλο μικρόφωνο, ξαναπές το");
            h.postDelayed(this, 7000);
        }
    };
    private TextView big, dots, feedback, history;
    private ProgressBar meter;
    private boolean askedMic = false;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (history != null) history.setText(ListenService.history());
            if (meter != null && mic == null) meter.setProgress(bar(ListenService.level));
            h.postDelayed(this, 300);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        sv.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(28), dp(22), dp(28));
        sv.addView(root);
        setContentView(sv);
        new Thread(() -> { try { Engine.get(this); } catch (Throwable t) { ListenService.note("Μηχανή: " + t); } }).start();
    }

    @Override protected void onResume() { super.onResume(); show(); h.post(refresh); }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(refresh);
        stopLearning();
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { show(); }

    private boolean micOk() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }

    private boolean accessOk() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    private void show() {
        stopLearning();
        root.removeAllViews();
        history = null; meter = null;
        if (!micOk()) showMic();
        else if (!Store.enrolled(this)) showLearn();
        else if (!accessOk()) showAccess();
        else showMain();
    }

    private void showMic() {
        title("Tok & Scroll", "Scroll στο TikTok με τη φωνή σου");
        para("Για να σε ακούει χρειάζεται το μικρόφωνο. Η φωνή σου δεν φεύγει από το κινητό: η εφαρμογή δεν έχει καν άδεια για ίντερνετ.");
        button("Άνοιγμα μικροφώνου", ACC, v -> {
            if (askedMic && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                return;
            }
            askedMic = true;
            requestPermissions(Build.VERSION.SDK_INT >= 33
                    ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}
                    : new String[]{Manifest.permission.RECORD_AUDIO}, 1);
        });
    }

    // ------------------------------------------------------------ εκμάθηση φωνής

    private void showLearn() {
        stopService(new Intent(this, ListenService.class));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        title("Κλείδωμα φωνής", "Σε ησυχία, με το κινητό εκεί που το κρατάς όταν βλέπεις TikTok");
        big = text("", 46, Color.WHITE, true);
        big.setGravity(Gravity.CENTER);
        big.setPadding(0, dp(70), 0, dp(12));
        dots = text("", 30, ACC, true);
        dots.setGravity(Gravity.CENTER);
        meter = bar();
        feedback = text("Ετοιμάζομαι…", 17, DIM, false);
        feedback.setGravity(Gravity.CENTER);
        feedback.setPadding(0, dp(18), 0, 0);
        button("Προσπέρασε την εκμάθηση", CARD, v -> { Store.saveVoice(this, learning); show(); });
        button("Αντιγραφή διάγνωσης", CARD, v -> copyDiag());
        step = 0; count = 0; fails = 0; okAt = 0;
        learning = Store.loadVoice(this);
        java.util.List<Commands.Cmd> todo = new java.util.ArrayList<>();
        for (Commands.Cmd k : ALL) if (learning.prints.get(k).isEmpty()) todo.add(k);
        if (todo.isEmpty()) todo.addAll(java.util.Arrays.asList(ALL));
        ORDER = todo.toArray(new Commands.Cmd[0]);
        prompt();
        final Mic m = new Mic();
        mic = m;
        new Thread(() -> {
            final Engine e;
            try { e = Engine.get(this); } catch (Throwable t) { h.post(() -> feedback.setText("Σφάλμα: " + t)); return; }
            h.post(() -> {
                if (mic != m) return;
                feedback.setText("Σε ακούω");
                h.removeCallbacks(tryOther);
                h.postDelayed(tryOther, 9000);
                m.start(this, Store.echo(this), new Mic.Listener() {
                    @Override public void onWord(float[] w, float loud) {
                        final String t = Commands.clean(e.hear(w));
                        final float[] p = e.print(w);
                        h.post(() -> { if (mic == m) learned(t, p); });
                    }
                    @Override public void onWindow(float[] w) {
                        final Commands.Cmd c = Commands.anywhere(e.hearWindow(w));
                        if (c == null) return;
                        final float[] p = e.printLoudest(w);
                        h.post(() -> { if (mic == m && step < ORDER.length && c == ORDER[step]) learned(c.name(), p); });
                    }
                    @Override public void onLevel(float l) { h.post(() -> { if (mic == m && meter != null) meter.setProgress(bar(l)); }); }
                    @Override public void onError(String s) { h.post(() -> { if (mic == m) feedback.setText(s); }); }
                });
            });
        }).start();
    }

    private void prompt() {
        big.setText("Πες «" + ORDER[step].name().toLowerCase(Locale.ROOT) + "»");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < TIMES; i++) b.append(i < count ? "●  " : "○  ");
        dots.setText(b.toString().trim());
    }

    private void learned(String heard, float[] print) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (step >= ORDER.length || now - okAt < 1900) return; // η ίδια λέξη ακούγεται και από τους δύο ελέγχους
        Commands.Cmd want = ORDER[step], got = Commands.match(heard);
        // Θέλουμε καθαρή ηχογράφηση· μόνο αν δυσκολεύεται πολύ δέχεται και μια άγνωστη γραφή
        if (got != want && (got != null || heard.length() < 3 || ++fails < 4)) {
            feedback.setText("Δεν το έπιασα καθαρά, ξαναπές το");
            return;
        }
        for (Commands.Cmd k : ORDER) if (k != want && learning.alias.get(k).contains(heard)) {
            feedback.setText("Μοιάζει με το «" + k.name().toLowerCase(Locale.ROOT) + "», ξαναπές το");
            return;
        }
        fails = 0; okAt = now;
        Store.p(this).edit().putInt("source", mic.source()).apply();
        Diag.log("εκμάθηση: " + want + " με είσοδο " + (mic.source() + 1));
        h.removeCallbacks(tryOther);
        h.postDelayed(tryOther, 9000);
        learning.alias.get(want).add(heard);
        learning.prints.get(want).add(print);
        feedback.setText("Ωραία!");
        if (++count >= TIMES) { count = 0; step++; }
        if (step >= ORDER.length) {
            Store.saveVoice(this, learning);
            show();
        } else prompt();
    }

    private void stopLearning() {
        h.removeCallbacks(tryOther);
        Mic m = mic;
        mic = null;
        if (m != null) m.stop();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    // ------------------------------------------------------------ προσβασιμότητα

    private void showAccess() {
        title("Η φωνή σου κλειδώθηκε ✓", "Ένα τελευταίο βήμα");
        para("Για να κάνει scroll και like στη θέση του δαχτύλου σου, άνοιξε την υπηρεσία:\n\nΕγκατεστημένες εφαρμογές → Tok & Scroll → Ενεργοποίηση");
        button("Άνοιγμα Προσβασιμότητας", ACC, v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
    }

    // ------------------------------------------------------------ κεντρική οθόνη

    private void showMain() {
        final boolean on = ListenService.running;
        title("Tok & Scroll", on ? "Σε ακούει. Πήγαινε στο TikTok." : "Κλειστό");
        button(on ? "Σταμάτα να ακούς" : "Ξεκίνα και άνοιξε το TikTok", on ? RED : ACC, v -> {
            if (on) { stopService(new Intent(this, ListenService.class)); h.postDelayed(this::show, 500); }
            else if (Store.separate(this)) startActivityForResult(((android.media.projection.MediaProjectionManager)
                    getSystemService(MEDIA_PROJECTION_SERVICE)).createScreenCaptureIntent(), 7);
            else begin(0, null);
        });
        meter = bar();

        LinearLayout c = card();
        add(c, "«next» ή «move»   επόμενο βίντεο και συνεχίζει μόνο του", 16, Color.WHITE);
        add(c, "«stop»   μένει στο βίντεο", 16, Color.WHITE);
        add(c, "«like»   ένα like στο βίντεο που βλέπεις", 16, Color.WHITE);
        add(c, "Στο ξεκίνημα το κινητό ζητάει άδεια εγγραφής: παίρνω μόνο τον ήχο του βίντεο, για να τον αφαιρώ από τη φωνή σου. Τίποτα δεν αποθηκεύεται.", 15, ACC);

        LinearLayout o = card();
        slider(o, 2, 30, Store.seconds(this), n -> "Αλλαγή βίντεο κάθε " + n + " δευτ.", n -> Store.p(this).edit().putInt("seconds", n).apply());
        slider(o, 10, 80, Math.round(Store.strict(this) * 100), n -> "Αυστηρότητα φωνής: " + n + "%", n -> Store.p(this).edit().putInt("strict2", n).apply());
        if (Build.VERSION.SDK_INT >= 29) check(o, "Διαχωρισμός φωνής από βίντεο", Store.separate(this), "separate");
        check(o, "Μόνο η δική μου φωνή", Store.lock(this), "lock");
        check(o, "Ένταση βίντεο έως τη μέση όσο ακούει", Store.duck(this), "cap2");
        check(o, "Αφαίρεση ήχου του κινητού (δοκιμαστικό)", Store.echo(this), "echo2");

        LinearLayout l = card();
        add(l, "Τι άκουσε", 14, DIM);
        history = add(l, ListenService.history(), 15, Color.WHITE);

        button("Αντιγραφή διάγνωσης", ACC, v -> copyDiag());
        button("Δοκιμή scroll χωρίς φωνή", CARD, v -> {
            ScrollService s = ScrollService.instance;
            if (s == null) { Diag.log("δοκιμή: η Προσβασιμότητα ΔΕΝ είναι συνδεδεμένη"); android.widget.Toast.makeText(this, "Η Προσβασιμότητα δεν είναι συνδεδεμένη. Κλείσε την και άνοιξέ την ξανά.", android.widget.Toast.LENGTH_LONG).show(); return; }
            s.testScroll();
            openTikTok();
        });

        button("Ξανά εκμάθηση φωνής", CARD, v -> {
            stopService(new Intent(this, ListenService.class));
            Store.saveVoice(this, new Store.Voice());
            Store.p(this).edit().putBoolean("enrolled3", false).apply();
            show();
        });
    }

    @Override protected void onActivityResult(int q, int code, Intent data) {
        super.onActivityResult(q, code, data);
        if (q == 7) begin(code, code == RESULT_OK ? data : null);
    }

    private void begin(int code, Intent data) {
        Intent i = new Intent(this, ListenService.class);
        if (data != null) i.putExtra("code", code).putExtra("data", data);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        h.postDelayed(this::openTikTok, 700);
        h.postDelayed(this::show, 500);
    }

    private void copyDiag() {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("διάγνωση", Diag.report(this)));
        android.widget.Toast.makeText(this, "Αντιγράφηκε. Κόλλησέ το στη συζήτηση.", android.widget.Toast.LENGTH_LONG).show();
    }

    private void openTikTok() {
        for (String p : new String[]{"com.zhiliaoapp.musically", "com.ss.android.ugc.trill", BuildConfig.CI_TARGET}) {
            if (p.isEmpty()) continue;
            Intent i = getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) { startActivity(i); return; }
        }
    }

    // ------------------------------------------------------------ μικρά εργαλεία εμφάνισης

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private static int bar(float l) { return (int) Math.max(0, Math.min(100, 100 + 20 * Math.log10(l * 4 + 1e-6) * 1.6)); }

    private void title(String a, String b) {
        text(a, 28, Color.WHITE, true);
        text(b, 16, DIM, false).setPadding(0, dp(4), 0, dp(18));
    }
    private void para(String s) { text(s, 17, 0xFFD5DCE1, false).setPadding(0, 0, 0, dp(18)); }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = add(root, s, sp, color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private TextView add(LinearLayout p, String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, dp(4), 0, dp(4));
        p.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }
    private GradientDrawable round(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(16));
        return g;
    }
    private void button(String s, int color, View.OnClickListener l) {
        TextView t = text(s, 18, color == ACC ? 0xFF06251F : Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(color));
        t.setPadding(dp(12), dp(17), dp(12), dp(17));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) t.getLayoutParams();
        lp.topMargin = dp(8); lp.bottomMargin = dp(8);
        t.setOnClickListener(l);
    }
    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD));
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        root.addView(c, lp);
        return c;
    }
    private ProgressBar bar() {
        ProgressBar p = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(100);
        p.setProgressTintList(android.content.res.ColorStateList.valueOf(ACC));
        root.addView(p, new LinearLayout.LayoutParams(-1, dp(18)));
        return p;
    }
    private void slider(LinearLayout p, int min, int max, int val, IntFunction<String> label, IntConsumer save) {
        TextView t = add(p, label.apply(val), 16, Color.WHITE);
        SeekBar s = new SeekBar(this);
        s.setMax(max - min);
        s.setProgress(val - min);
        s.setProgressTintList(android.content.res.ColorStateList.valueOf(ACC));
        s.setThumbTintList(android.content.res.ColorStateList.valueOf(ACC));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean u) { t.setText(label.apply(v + min)); if (u) save.accept(v + min); }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        p.addView(s, new LinearLayout.LayoutParams(-1, dp(40)));
    }
    private void check(LinearLayout p, String s, boolean val, String key) {
        CheckBox c = new CheckBox(this);
        c.setText(s); c.setTextSize(16); c.setTextColor(Color.WHITE);
        c.setButtonTintList(android.content.res.ColorStateList.valueOf(ACC));
        c.setChecked(val);
        c.setOnCheckedChangeListener((b, v) -> {
            Store.p(this).edit().putBoolean(key, v).apply();
            if (ListenService.running) { stopService(new Intent(this, ListenService.class)); h.postDelayed(this::show, 400); }
        });
        p.addView(c);
    }
}
