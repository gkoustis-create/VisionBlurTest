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
import android.os.Build;
import android.os.IBinder;

import java.util.ArrayDeque;

/** Ακούει όσο είσαι στο TikTok. Κλείνει από την εφαρμογή, από την ειδοποίηση ή όταν σβήσει η οθόνη. */
public class ListenService extends Service {
    static volatile boolean running = false;
    static volatile float level = 0;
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
                .setContentText("Πες scroll, stop ή like").setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Κλείσιμο", stop).build()).build();
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(1, n);
        } catch (Throwable t) { note("Δεν ξεκίνησε: " + t); stopSelf(); return START_NOT_STICKY; }
        if (running) return START_NOT_STICKY;
        running = true;
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        final Store.Voice voice = Store.loadVoice(this);
        ScrollService s0 = ScrollService.instance;
        Diag.log("ξεκίνησε να ακούει, υπηρεσία κινήσεων=" + (s0 != null));
        if (s0 != null) s0.say("🎤 Ακούω");
        mic.start(this, Store.echo(this), new Mic.Listener() {
            @Override public void onWord(float[] w, float loud) {
                Judge.Verdict v = Judge.judge(Engine.get(ListenService.this), voice, Store.lock(ListenService.this),
                        Store.strict(ListenService.this), w, loud);
                if (!running) return;
                Diag.log(String.format(java.util.Locale.US, "λέξη %dms, %.1fx πάνω από γύρω, κείμενο «%s», ομοιότητα %.2f, όριο %.2f", w.length / 16, loud, v.text, v.score, v.need));
                note(v.describe());
                ScrollService s = ScrollService.instance;
                if (v.accepted && s != null) s.command(v.cmd);
                else if (s != null) s.say("🎤 " + v.describe());
                else if (v.accepted) note("Η Προσβασιμότητα είναι κλειστή");
            }
            @Override public void onLevel(float l) { level = l; }
            @Override public void onError(String m) { note(m); stopSelf(); }
        });
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        Diag.log("σταμάτησε να ακούει");
        if (running) { try { unregisterReceiver(screenOff); } catch (Throwable ignored) { } }
        running = false;
        level = 0;
        mic.stop();
        ScrollService s = ScrollService.instance;
        if (s != null) { s.halt(); s.hidePill(); }
        super.onDestroy();
    }
}
