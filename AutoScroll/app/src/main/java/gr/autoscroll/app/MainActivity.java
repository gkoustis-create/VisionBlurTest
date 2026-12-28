package gr.autoscroll.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.LinkedHashMap;
import java.util.Map;

public class MainActivity extends Activity {

    private static final String[] NUMERIC = {"like_pct", "cap_like", "cap_follow", "cap_unfollow", "fgap_min", "fgap_max", "visit_min", "visit_max", "search_per_query"};

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Map<String, EditText> fields = new LinkedHashMap<>();
    private TextView statusView, statsView, resultView, infoView, crashView;

    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            statusView.setText(BotService.status);
            statsView.setText(Limits.summary(MainActivity.this));
            infoView.setText("Android API " + android.os.Build.VERSION.SDK_INT
                    + " · υπηρεσία ενεργή στο Android: " + (serviceEnabled() ? "ναι" : "όχι")
                    + " · υπηρεσία συνδεδεμένη: " + (BotService.instance != null ? "ναι" : "όχι"));
            crashView.setText(Limits.getStr(MainActivity.this, "last_crash", "(κανένα)"));
            String r = BotService.lastResult;
            resultView.setText(r.isEmpty() ? "(δεν υπάρχει αποτέλεσμα ελέγχου ακόμη)" : r);
            h.postDelayed(this, 1000);
        }
    };

    private boolean serviceEnabled() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName());
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private TextView text(LinearLayout parent, String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(6), 0, dp(6));
        parent.addView(t);
        return t;
    }

    private Button button(LinearLayout parent, String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        parent.addView(b);
        return b;
    }

    private void field(LinearLayout parent, String label, String key, String def, boolean numeric) {
        text(parent, label, 13, false);
        EditText e = new EditText(this);
        e.setSingleLine(false);
        if (numeric) {
            e.setText(String.valueOf(Limits.getInt(this, key, Integer.parseInt(def))));
            e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        } else {
            e.setText(Limits.getStr(this, key, def));
        }
        parent.addView(e);
        fields.put(key, e);
    }

    private void saveFields() {
        android.content.SharedPreferences.Editor ed = Limits.prefs(this).edit();
        for (Map.Entry<String, EditText> en : fields.entrySet()) {
            String key = en.getKey();
            String val = en.getValue().getText().toString().trim();
            boolean numeric = false;
            for (String k : NUMERIC) if (k.equals(key)) numeric = true;
            if (numeric) {
                try { ed.putInt(key, Integer.parseInt(val)); } catch (Exception ignored) { }
            } else {
                ed.putString(key, val);
            }
        }
        ed.apply();
    }

    private void startMode(BotService.Mode m) {
        BotService s = BotService.instance;
        if (s == null) {
            Toast.makeText(this, "Πρώτα ενεργοποίησε την υπηρεσία (βήμα 1)", Toast.LENGTH_LONG).show();
            return;
        }
        saveFields();
        s.start(m);
        Intent i = getPackageManager().getLaunchIntentForPackage("com.zhiliaoapp.musically");
        if (i != null) startActivity(i);
    }

    private void copy(String label, String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(label, s));
        Toast.makeText(this, "Αντιγράφηκε", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Νέες προεπιλογές για το like (μία φορά): 50% και 300 την ημέρα
        if (Limits.getInt(this, "defaults_v", 0) < 3) {
            Limits.prefs(this).edit().putInt("like_pct", 85).putInt("cap_like", 300).putInt("visit_min", 2).putInt("visit_max", 3).putInt("visit_likes", 4).putInt("defaults_v", 3).apply();
        }
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(32), dp(16), dp(32));
        sv.addView(root);

        text(root, "AutoScroll", 24, true);
        statusView = text(root, "", 15, true);
        statsView = text(root, "", 13, false);
        infoView = text(root, "", 12, false);

        text(root, "Βήμα 1 — ενεργοποίηση (μία φορά)", 16, true);
        text(root, "Αν το Android δεν σε αφήνει να ενεργοποιήσεις την υπηρεσία (γκρι), πάτα πρώτα "
                + "«Πληροφορίες εφαρμογής» → τρεις τελείες πάνω δεξιά → «Να επιτρέπονται οι περιορισμένες ρυθμίσεις». "
                + "Μετά πάτα «Ρυθμίσεις προσβασιμότητας» → AutoScroll → ενεργοποίηση.", 13, false);
        button(root, "Πληροφορίες εφαρμογής", v -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        });
        button(root, "Ρυθμίσεις προσβασιμότητας", v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        text(root, "Βήμα 2 — ρυθμίσεις ασφαλείας", 16, true);
        text(root, "Τα όρια έχουν σταθερό ταβάνι που δεν ξεπερνιέται (like 600, follow 100, unfollow 100 ανά ημέρα, "
                + "και ανά ώρα like 100, follow 10, unfollow 12).", 12, false);
        field(root, "Πιθανότητα like σε κάθε βίντεο (%)", "like_pct", "50", true);
        field(root, "Μέγιστα like ανά ημέρα", "cap_like", String.valueOf(Limits.defaultDay("like")), true);
        field(root, "Μέγιστα follow ανά ημέρα", "cap_follow", String.valueOf(Limits.defaultDay("follow")), true);
        field(root, "Μέγιστα unfollow ανά ημέρα", "cap_unfollow", String.valueOf(Limits.defaultDay("unfollow")), true);
        text(root, "Follow μέσα στο Like & scroll: ακολουθεί τον δημιουργό του βίντεο κάθε τυχαίο αριθμό βίντεο ανάμεσα σε δύο τιμές. "
                + "Βάλε 0 στο «έως» για να μην κάνει καθόλου follow.", 12, false);
        field(root, "Follow κάθε τόσα βίντεο: από", "fgap_min", "3", true);
        field(root, "Follow κάθε τόσα βίντεο: έως (0 = όχι follow)", "fgap_max", "10", true);
        text(root, "Επίσκεψη σε προφίλ: κάθε τόσα βίντεο μπαίνει στο προφίλ του δημιουργού, βάζει γρήγορα like σε 4 βίντεο και γυρνάει πίσω. Βάλε 0 στο «έως» για να μην το κάνει.", 12, false);
        field(root, "Επίσκεψη προφίλ κάθε τόσα βίντεο: από", "visit_min", "10", true);
        field(root, "Επίσκεψη προφίλ κάθε τόσα βίντεο: έως (0 = όχι επισκέψεις)", "visit_max", "15", true);

        text(root, "Αναζήτηση: γράψε λέξεις ή ονόματα εταιρειών/λογαριασμών, ΜΙΑ ΑΝΑ ΓΡΑΜΜΗ. Το πρόγραμμα τα ψάχνει ένα-ένα στο TikTok, "
                + "ανοίγει την καρτέλα Χρηστών και κάνει follow στα αποτελέσματα (με τα όρια follow που έχεις βάλει).", 12, false);
        field(root, "Λέξεις αναζήτησης (μία ανά γραμμή)", "search_queries", "ασημένια κοσμήματα\nsilver jewelry\nχειροποίητα κοσμήματα", false);
        field(root, "Πόσα follow ανά αναζήτηση πριν περάσει στην επόμενη", "search_per_query", "5", true);

        text(root, "Βήμα 3 — λειτουργίες", 16, true);
        button(root, "Like & scroll (άνοιξε βίντεο στο TikTok)", v -> startMode(BotService.Mode.LIKE_SCROLL));
        text(root, "Για τις επόμενες 3: άνοιξε στο TikTok Προφίλ → Following (ή τη λίστα που θέλεις) και μετά πάτα το κουμπί.", 12, false);
        button(root, "Έλεγχος ποιοι δεν σε ακολουθούν πίσω (μόνο διαβάζει)", v -> startMode(BotService.Mode.SCAN));
        button(root, "Unfollow όσων δεν σε ακολουθούν πίσω", v -> startMode(BotService.Mode.UNFOLLOW));
        button(root, "Follow από τη λίστα που βλέπεις", v -> startMode(BotService.Mode.FOLLOW));
        text(root, "Για την αναζήτηση ξεκίνα από την αρχική του TikTok (βίντεο), όχι από λίστα:", 12, false);
        button(root, "Αναζήτηση & Follow (από τις λέξεις παραπάνω)", v -> startMode(BotService.Mode.SEARCH));
        Button stop = button(root, "ΣΤΟΠ", v -> {
            BotService s = BotService.instance;
            if (s != null) s.stop("Σταμάτησε");
        });
        stop.setTextColor(0xFFD32F2F);

        text(root, "Αποτέλεσμα ελέγχου", 16, true);
        resultView = text(root, "", 13, false);
        button(root, "Αντιγραφή αποτελέσματος", v -> copy("followback", BotService.lastResult));

        text(root, "Διάγνωση (αν κάτι δεν πατιέται σωστά)", 16, true);
        text(root, "Πάτα το κουμπί, πήγαινε στην οθόνη του TikTok που δεν δουλεύει, περίμενε 6 δευτερόλεπτα, "
                + "γύρνα εδώ, πάτα «Αντιγραφή dump» και στείλε το μου.", 12, false);
        button(root, "Dump οθόνης σε 6 δευτερόλεπτα", v -> {
            BotService s = BotService.instance;
            if (s == null) {
                Toast.makeText(this, "Πρώτα ενεργοποίησε την υπηρεσία", Toast.LENGTH_LONG).show();
                return;
            }
            s.dumpAfter(6000);
            Intent i = getPackageManager().getLaunchIntentForPackage("com.zhiliaoapp.musically");
            if (i != null) startActivity(i);
        });
        button(root, "Αντιγραφή dump", v -> copy("dump", BotService.lastDump));

        text(root, "Τελευταίο σφάλμα της εφαρμογής", 16, true);
        crashView = text(root, "", 11, false);
        button(root, "Αντιγραφή σφάλματος", v -> copy("crash", Limits.getStr(this, "last_crash", "(κανένα)")));

        text(root, "Ονόματα κουμπιών του TikTok (προχωρημένα, χωρισμένα με κόμμα)", 14, true);
        field(root, "Αμοιβαίο follow (Friends)", "lbl_mutual", BotService.DEF_MUTUAL, false);
        field(root, "Το ακολουθείς (Following)", "lbl_following", BotService.DEF_FOLLOWING, false);
        field(root, "Follow", "lbl_follow", BotService.DEF_FOLLOW, false);
        field(root, "Επιβεβαίωση unfollow", "lbl_confirm", BotService.DEF_CONFIRM, false);
        button(root, "Αποθήκευση ρυθμίσεων", v -> {
            saveFields();
            Toast.makeText(this, "Αποθηκεύτηκαν", Toast.LENGTH_SHORT).show();
        });

        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        h.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(refresher);
        saveFields();
    }
}
