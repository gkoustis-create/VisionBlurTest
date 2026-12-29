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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/** Ό,τι βλέπει ο πελάτης: μικρόφωνο → εκμάθηση → Προσβασιμότητα → ένα κουμπί. */
public class MainActivity extends Activity {
    static final int BG = 0xFF101418, CARD = 0xFF1B2229, ACC = 0xFF2EC4A6, DIM = 0xFF9BA7B0, LINE = 0xFF2A333B;
    private static final Commands.Cmd[] ALL = {Commands.Cmd.NEXT, Commands.Cmd.STOP, Commands.Cmd.LIKE};
    /** Μόνο όσες λέξεις δεν έχει μάθει ακόμα. */
    private Commands.Cmd[] ORDER = ALL;
    private static final int TIMES = 3;

    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private Mic mic;                  // μόνο για την εκμάθηση
    private Store.Voice learning;
    private int step, count, fails;
    private long okAt;
    /** Αν δεν σε πιάνει για λίγο, δοκιμάζει άλλη είσοδο μικροφώνου και δίνει και διέξοδο. */
    private final Runnable tryOther = new Runnable() {
        @Override public void run() {
            if (mic == null) return;
            mic.nextSource();
            feedback.setText(R.string.learn_other);
            skip.setVisibility(View.VISIBLE);
            h.postDelayed(this, 7000);
        }
    };
    private TextView big, stepNo, dots, feedback, skip, state, ear;
    private MicButton orb;
    private boolean askedMic = false;
    private int ticks;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (state != null) update();
            h.postDelayed(this, 120);
        }
    };

    @Override protected void attachBaseContext(android.content.Context b) {
        // Μόνο στο εικονικό κινητό: δείχνει τις οθόνες και στα ελληνικά
        if (!BuildConfig.CI_TARGET.isEmpty() && new java.io.File(b.getFilesDir(), "el").exists()) {
            android.content.res.Configuration c = new android.content.res.Configuration(b.getResources().getConfiguration());
            c.setLocale(new Locale("el", "GR"));
            b = b.createConfigurationContext(c);
        }
        super.attachBaseContext(b);
    }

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
        root.setPadding(dp(24), dp(24), dp(24), dp(16));
        sv.addView(root);
        setContentView(sv);
        new Thread(() -> { try { Engine.get(this); } catch (Throwable t) { Diag.log("Μηχανή: " + t); } }).start();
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
        state = null; orb = null;
        if (!micOk()) showMic();
        else if (!Store.enrolled(this)) showLearn();
        else if (!accessOk()) showAccess();
        else showMain();
    }

    private void showMic() {
        title("Tok & Scroll", R.string.tagline);
        space(1);
        orb(200).set(false, "");
        space(1);
        TextView t = text(getString(R.string.mic_why), 17, 0xFFD5DCE1);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(20));
        button(R.string.mic_open, v -> {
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
        title(getString(R.string.learn_title), R.string.learn_sub);
        space(1);
        stepNo = center("", 15, DIM);
        center(getString(R.string.learn_say), 20, Color.WHITE).setPadding(0, dp(14), 0, 0);
        big = center("", 52, Color.WHITE);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        dots = center("", 26, ACC);
        space(1);
        orb = orb(180);
        orb.set(true, "");
        feedback = center(getString(R.string.learn_wait), 18, DIM);
        feedback.setPadding(0, dp(10), 0, 0);
        space(1);
        skip = link(R.string.learn_skip, v -> { Store.saveVoice(this, learning); show(); });
        skip.setVisibility(View.INVISIBLE);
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
            try { e = Engine.get(this); } catch (Throwable t) { h.post(() -> { Diag.log("Μηχανή: " + t); feedback.setText(R.string.mic_problem); }); return; }
            h.post(() -> {
                if (mic != m) return;
                feedback.setText(R.string.learn_hear);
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
                    @Override public void onLevel(float l) { h.post(() -> { if (mic == m && orb != null) orb.level(loud(l)); }); }
                    @Override public void onError(String s) { h.post(() -> { if (mic == m) { Diag.log(s); feedback.setText(R.string.mic_problem); } }); }
                });
            });
        }).start();
    }

    private void prompt() {
        stepNo.setText(getString(R.string.learn_step, step + 1, ORDER.length));
        big.setText(ORDER[step].name().toLowerCase(Locale.ROOT));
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
            feedback.setText(R.string.learn_again);
            return;
        }
        for (Commands.Cmd k : ORDER) if (k != want && learning.alias.get(k).contains(heard)) {
            feedback.setText(getString(R.string.learn_like, k.name().toLowerCase(Locale.ROOT)));
            return;
        }
        fails = 0; okAt = now;
        Store.p(this).edit().putInt("source", mic.source()).apply();
        Diag.log("εκμάθηση: " + want + " με είσοδο " + (mic.source() + 1));
        h.removeCallbacks(tryOther);
        h.postDelayed(tryOther, 9000);
        learning.alias.get(want).add(heard);
        learning.prints.get(want).add(print);
        feedback.setText(R.string.learn_ok);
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
        title(getString(R.string.access_title), R.string.access_sub);
        space(1);
        text(getString(R.string.access_why), 17, 0xFFD5DCE1).setPadding(0, 0, 0, dp(12));
        LinearLayout c = card();
        int[] s = {R.string.access_1, R.string.access_2, R.string.access_3};
        for (int i = 0; i < s.length; i++) row(c, String.valueOf(i + 1), 34, getString(s[i]), i > 0);
        space(2);
        button(R.string.access_open, v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
    }

    // ------------------------------------------------------------ κεντρική οθόνη

    private void showMain() {
        TextView t = text("Tok & Scroll", 28, Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setOnLongClickListener(v -> { support(); return true; });
        space(1);
        orb = orb(236);
        orb.setOnClickListener(v -> toggle());
        state = center("", 18, DIM);
        state.setPadding(0, dp(6), 0, 0);
        space(1);

        LinearLayout c = card();
        row(c, "next", 68, getString(R.string.word_next), false);
        row(c, "stop", 68, getString(R.string.word_stop), true);
        row(c, "like", 68, getString(R.string.word_like), true);

        LinearLayout s = card();
        s.setOrientation(LinearLayout.HORIZONTAL);
        s.setGravity(Gravity.CENTER_VERTICAL);
        s.setPadding(dp(16), dp(10), dp(10), dp(10));
        add(s, getString(R.string.every), 16, Color.WHITE).setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        TextView n = new TextView(this);
        round(s, "–", R.string.less, v -> time(n, -1));
        n.setTextSize(17); n.setTextColor(Color.WHITE); n.setTypeface(Typeface.DEFAULT_BOLD); n.setGravity(Gravity.CENTER);
        n.setMinWidth(dp(76)); n.setMaxLines(1);
        s.addView(n);
        time(n, 0);
        round(s, "+", R.string.more, v -> time(n, 1));

        ear = center("", 15, DIM);
        ear.setPadding(0, dp(14), 0, 0);
        link(R.string.relearn, v -> new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setMessage(R.string.relearn_ask).setNegativeButton(R.string.no, null)
                .setPositiveButton(R.string.yes, (d, w) -> {
                    stopService(new Intent(this, ListenService.class));
                    Store.saveVoice(this, new Store.Voice());
                    Store.p(this).edit().putBoolean("enrolled3", false).apply();
                    show();
                }).show());
        ticks = 0;
        update();
    }

    private void update() {
        boolean on = ListenService.running;
        orb.set(on, getString(on ? R.string.stop : R.string.start));
        orb.level(loud(ListenService.level));
        String s = getString(on ? R.string.state_on : ListenService.failed ? R.string.mic_problem : R.string.state_off);
        if (!s.contentEquals(state.getText())) { state.setText(s); state.setTextColor(on ? ACC : DIM); }
        if (ticks++ % 8 != 0) return;
        boolean e = Mic.earphone(this);
        String t = e ? "✓  " + getString(R.string.ear_on) : getString(R.string.ear_off);
        if (!t.contentEquals(ear.getText())) { ear.setText(t); ear.setTextColor(e ? ACC : DIM); }
    }

    private void time(TextView n, int add) {
        int v = Math.max(2, Math.min(30, Store.seconds(this) + add));
        if (add != 0) Store.p(this).edit().putInt("seconds", v).apply();
        n.setText(getString(R.string.seconds, v));
    }

    private void toggle() {
        if (ListenService.running) { stopService(new Intent(this, ListenService.class)); return; }
        if (ScrollService.instance == null) {
            android.widget.Toast.makeText(this, R.string.access_lost, android.widget.Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        Intent i = new Intent(this, ListenService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        h.postDelayed(() -> { if (ListenService.running) openTikTok(); }, 700);
    }

    /** Κρυφό, για υποστήριξη: παρατεταμένο πάτημα στον τίτλο. */
    private void support() {
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setItems(new String[]{"Αντιγραφή διάγνωσης", "Δοκιμή scroll χωρίς φωνή"}, (d, w) -> {
                    if (w == 0) {
                        ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                                .setPrimaryClip(android.content.ClipData.newPlainText("διάγνωση", Diag.report(this)));
                        android.widget.Toast.makeText(this, "Αντιγράφηκε", android.widget.Toast.LENGTH_LONG).show();
                    } else if (ScrollService.instance != null) { ScrollService.instance.testScroll(); openTikTok(); }
                }).show();
    }

    private void openTikTok() {
        for (String p : new String[]{"com.zhiliaoapp.musically", "com.ss.android.ugc.trill", BuildConfig.CI_TARGET}) {
            if (p.isEmpty()) continue;
            Intent i = getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) { startActivity(i); return; }
        }
        android.widget.Toast.makeText(this, R.string.no_tiktok, android.widget.Toast.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------ μικρά εργαλεία εμφάνισης

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private static float loud(float l) { return (float) Math.max(0, Math.min(1, 1 + 0.32 * Math.log10(l * 4 + 1e-6))); }

    private void title(String a, int b) {
        text(a, 28, Color.WHITE).setTypeface(Typeface.DEFAULT_BOLD);
        text(getString(b), 17, DIM);
    }
    private TextView text(String s, int sp, int color) { return add(root, s, sp, color); }
    private TextView center(String s, int sp, int color) {
        TextView t = text(s, sp, color);
        t.setGravity(Gravity.CENTER);
        return t;
    }
    private TextView add(LinearLayout p, String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setLineSpacing(0, 1.12f);
        p.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }
    /** Κενό που μοιράζει ό,τι χώρος περισσεύει. */
    private void space(int weight) {
        View v = new View(this);
        v.setMinimumHeight(dp(12));
        root.addView(v, new LinearLayout.LayoutParams(-1, 0, weight));
    }
    private MicButton orb(int size) {
        MicButton m = new MicButton(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(size), dp(size));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(m, lp);
        return m;
    }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(radius));
        return g;
    }
    private void button(int s, View.OnClickListener l) {
        TextView t = center(getString(s), 18, 0xFF06251F);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setBackground(shape(ACC, 18));
        t.setPadding(dp(12), dp(18), dp(12), dp(18));
        ((LinearLayout.LayoutParams) t.getLayoutParams()).bottomMargin = dp(12);
        t.setOnClickListener(l);
    }
    private TextView link(int s, View.OnClickListener l) {
        TextView t = center(getString(s), 15, DIM);
        t.setPadding(dp(12), dp(14), dp(12), dp(14));
        t.setPaintFlags(t.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        t.setOnClickListener(l);
        return t;
    }
    private void round(LinearLayout p, String s, int name, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(24)); t.setTextColor(ACC);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setBackground(shape(LINE, 24));
        t.setContentDescription(getString(name));
        t.setOnClickListener(l);
        p.addView(t, new LinearLayout.LayoutParams(dp(48), dp(48)));
    }
    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(shape(CARD, 18));
        c.setPadding(dp(16), dp(4), dp(16), dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        root.addView(c, lp);
        return c;
    }
    private void row(LinearLayout c, String word, int minWidth, String what, boolean line) {
        if (line) { View v = new View(this); v.setBackgroundColor(LINE); c.addView(v, new LinearLayout.LayoutParams(-1, dp(1))); }
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(11), 0, dp(11));
        TextView w = new TextView(this);
        w.setText(word); w.setTextSize(19); w.setTextColor(ACC); w.setTypeface(Typeface.DEFAULT_BOLD);
        w.setMinWidth(Math.round(dp(minWidth) * Math.max(1, getResources().getConfiguration().fontScale)));
        r.addView(w);
        add(r, what, 16, Color.WHITE).setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(r);
    }
}
