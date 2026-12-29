package gr.gkoustis.voicescroll;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.IBinder;

import java.util.ArrayDeque;

/** Ακούει όσο είσαι στο TikTok. Κλείνει από την εφαρμογή, από την ειδοποίηση ή όταν σβήσει η οθόνη. */
public class ListenService extends Service {
    static volatile boolean running = false;
    static volatile float level = 0;
    private static volatile long lastVoice = 0;

    /** Ακούγεται κάποιος να μιλάει αυτή τη στιγμή (ή μόλις τώρα). */
    static boolean someoneSpeaks() { return running && android.os.SystemClock.elapsedRealtime() - lastVoice < 900; }
    static final ArrayDeque<String> log = new ArrayDeque<>();

    private final Mic mic = new Mic();
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { Diag.log("έσβησε η οθόνη"); stopSelf(); }
    };

    static void note(String s) {
        Diag.log(s);
        synchronized (log) { log.addFirst(s); while (log.size() > 12) log.removeLast(); }
    }

    static String history() {
        synchronized (log) { return log.isEmpty() ? "Τίποτα ακόμα" : String.join("\n", log); }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && "stop".equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        NotificationManager nm = getSystemService(NotificationManager.class);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("mic", "Φωνητικές εντολές", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "mic");
        } else b = new Notification.Builder(this);
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ListenService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = b.setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("Το Tok & Scroll ακούει")
                .setContentText("Πες next, stop ή like").setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Κλείσιμο", stop).build()).build();
        try {
            boolean cast = i != null && i.hasExtra("data") && Build.VERSION.SDK_INT >= 29;
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    | (cast ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION : 0));
            else if (Build.VERSION.SDK_INT == 29 && cast) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            else startForeground(1, n);
        } catch (Throwable t) { note("Δεν ξεκίνησε: " + t); stopSelf(); return START_NOT_STICKY; }
        if (running) return START_NOT_STICKY;
        running = true;
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        final Store.Voice voice = Store.loadVoice(this);
        ScrollService s0 = ScrollService.instance;
        Diag.log("ξεκίνησε να ακούει, υπηρεσία κινήσεων=" + (s0 != null));
        if (s0 != null) s0.say("🎤 Ακούω");
        startSeparation(i);
        cap.run();
        mic.start(this, Store.echo(this), new Mic.Listener() {
            @Override public void onWord(float[] w, float loud) {
                Judge.Verdict v = Judge.judge(Engine.get(ListenService.this), voice, Store.lock(ListenService.this),
                        Store.strict(ListenService.this), w, loud);
                if (!running) return;
                if (v.cmd == null) { // μόνο αριθμοί, ποτέ τι ειπώθηκε
                    Diag.ignored++;
                    Diag.log(String.format(java.util.Locale.US, "άλλος ήχος %dms, %.1fx πάνω από γύρω", w.length / 16, loud));
                    return;
                }
                Diag.log(String.format(java.util.Locale.US, v.cmd + " %dms, %.1fx πάνω από γύρω, ομοιότητα %.2f, όριο %.2f", w.length / 16, loud, v.score, v.need));
                note(v.describe());
                ScrollService s = ScrollService.instance;
                if (v.accepted && s != null) fire(s, v.cmd);
                else if (s != null) s.say("🎤 " + v.describe());
                else if (v.accepted) note("Η Προσβασιμότητα είναι κλειστή");
            }
            @Override public void onWindow(float[] w) {
                Engine e = Engine.get(ListenService.this);
                String t = e.hearWindow(w);
                Commands.Cmd c = Commands.anywhere(t);
                if (c != null && Store.lock(ListenService.this) && !voice.prints.get(c).isEmpty()) {
                    float need = Store.strict(ListenService.this), like = e.likeness(w, voice.prints.get(c), need);
                    if (!recent(c)) Diag.log(String.format(java.util.Locale.US, "%s σε συνεχή ήχο, ομοιότητα %.2f, όριο %.2f", c, like, need));
                    if (like < need) c = null;
                } else if (Mic.speakerPlays(ListenService.this) && !separated()) c = Commands.inNoise(t); // χωρίς κλείδωμα, πιο αυστηρά
                ScrollService s = ScrollService.instance;
                if (c == null || !running || s == null) return;
                if (fire(s, c)) note(c + " ✓");
            }
            private float quiet = 0.01f;
            @Override public void onLevel(float l) {
                level = l;
                if (l > 2.3f * quiet && l > 0.006f) lastVoice = android.os.SystemClock.elapsedRealtime();
                quiet += (l - quiet) * (l < quiet ? 0.1f : 0.004f); // πέφτει γρήγορα, ανεβαίνει αργά
            }
            @Override public void onError(String m) { note(m); stopSelf(); }
        });
        return START_NOT_STICKY;
    }

    private android.media.projection.MediaProjection projection;
    private InnerSound inner;
    private int lastVolume = -1;

    private void startSeparation(Intent i) {
        if (Build.VERSION.SDK_INT < 29 || i == null || !i.hasExtra("data")) { Diag.log(Mic.speakerPlays(this) ? "ηχείο, χωρίς διαχωρισμό (δεν δόθηκε άδεια)" : "ακουστικό: δεν χρειάζεται διαχωρισμός"); return; }
        try {
            projection = ((android.media.projection.MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE))
                    .getMediaProjection(i.getIntExtra("code", 0), (Intent) i.getParcelableExtra("data"));
            projection.registerCallback(new android.media.projection.MediaProjection.Callback() {
                @Override public void onStop() { Diag.log("η άδεια ήχου έληξε"); }
            }, h);
            Separator sep = new Separator();
            inner = new InnerSound(projection, sep);
            mic.separator = sep;
            Diag.log("διαχωρισμός: ξεκίνησε");
        } catch (Throwable t) { Diag.log("διαχωρισμός: απέτυχε " + t); }
    }

    /** Ο διαχωρισμός έχει κουμπώσει και όντως αφαιρεί τον ήχο του βίντεο. */
    private boolean separated() {
        Separator s = mic.separator;
        return s != null && s.locked() && s.reductionDb() > 5;
    }

    private Commands.Cmd last;
    private long lastAt;

    private boolean recent(Commands.Cmd c) { return c == last && android.os.SystemClock.elapsedRealtime() - lastAt < 2200; }

    /** Η ίδια εντολή ακούγεται και από τους δύο ελέγχους· εκτελείται μία φορά. */
    private boolean fire(ScrollService s, Commands.Cmd c) {
        if (recent(c)) return false;
        long now = android.os.SystemClock.elapsedRealtime();
        last = c; lastAt = now;
        s.command(c);
        return true;
    }

    // --- χαμήλωμα του βίντεο όσο ακούει· στο κλείσιμο επιστρέφει όπως ήταν
    private int before = -1, set = -1;

    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable cap = new Runnable() {
        @Override public void run() { if (!running) return;
            duck();
            int v = ((AudioManager) getSystemService(AUDIO_SERVICE)).getStreamVolume(AudioManager.STREAM_MUSIC);
            Separator s = mic.separator;
            if (v != lastVolume && s != null) s.levelChanged();
            lastVolume = v;
            h.postDelayed(this, 300);
        }
    };

    /** Δεν αφήνει το ηχείο να ανέβει πάνω από τη μέση όσο ακούει. */
    private void duck() {
        if (!Store.duck(this) || !Mic.speakerPlays(this)) return;
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        int now = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int low = Math.max(1, Math.round(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 0.5f - 0.01f));
        if (now <= low) return;
        try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, low, 0);
            if (before < 0) before = now;
            set = low;
            Diag.log("όριο έντασης: από " + now + " σε " + low);
        } catch (Throwable t) { Diag.log("δεν χαμήλωσε ο ήχος: " + t); }
    }

    private void unduck() {
        if (before < 0) return;
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        // Αν τον άλλαξες εσύ στο μεταξύ, μένει όπως τον έβαλες
        try { if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == set) am.setStreamVolume(AudioManager.STREAM_MUSIC, before, 0); } catch (Throwable ignored) { }
        before = -1;
    }

    @Override public void onDestroy() {
        Diag.log("σταμάτησε να ακούει");
        if (running) { try { unregisterReceiver(screenOff); } catch (Throwable ignored) { } }
        running = false;
        level = 0;
        h.removeCallbacks(cap);
        mic.stop();
        if (inner != null) inner.stop();
        if (projection != null) { try { projection.stop(); } catch (Throwable ignored) { } }
        unduck();
        ScrollService s = ScrollService.instance;
        if (s != null) { s.halt(); s.hidePill(); }
        super.onDestroy();
    }
}
