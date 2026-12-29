package gr.gkoustis.voicescroll;

import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.provider.Settings;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Ημερολόγιο διάγνωσης. Κρατάει μόνο κείμενο και αριθμούς, ποτέ ήχο, και δεν φεύγει μόνο του από το κινητό. */
final class Diag {
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    /** Πόσοι άλλοι ήχοι αγνοήθηκαν. Μόνο το πλήθος, ποτέ τι ειπώθηκε. */
    static volatile int ignored = 0;
    private Diag() { }

    static void log(String s) {
        String t = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        synchronized (lines) { lines.addLast(t + " " + s); while (lines.size() > 250) lines.removeFirst(); }
        android.util.Log.i("VS_DIAG", s);
    }

    static String report(Context c) {
        StringBuilder b = new StringBuilder("=== Tok & Scroll διάγνωση ===\n");
        try {
            b.append("έκδοση ").append(c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName);
        } catch (Exception ignored) { }
        b.append(" · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE).append('\n');
        String a = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        b.append("Προσβασιμότητα: ανοιχτή=").append(a != null && a.contains(c.getPackageName() + "/"))
                .append(" συνδεδεμένη=").append(ScrollService.instance != null).append('\n');
        b.append("Ακούει τώρα=").append(ListenService.running).append(" εκμάθηση=").append(Store.enrolled(c))
                .append(" κλείδωμα=").append(Store.lock(c)).append(" αυστηρότητα=").append(Store.strict(c))
                .append(" αφαίρεση ήχου=").append(Store.echo(c)).append(" δευτ=").append(Store.seconds(c)).append('\n');
        b.append("Άλλοι ήχοι που αγνοήθηκαν: ").append(ignored).append(" · χαμήλωμα βίντεο=").append(Store.duck(c)).append('\n');
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        b.append("Ένταση βίντεο ").append(am.getStreamVolume(AudioManager.STREAM_MUSIC)).append('/')
                .append(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).append(" mode=").append(am.getMode()).append('\n');
        b.append("έξοδοι ήχου:");
        for (android.media.AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) b.append(' ').append(d.getType());
        b.append(" · παίζει από ηχείο=").append(Mic.speakerPlays(c)).append('\n');
        Store.Voice v = Store.loadVoice(c);
        for (Commands.Cmd k : Commands.Cmd.values()) {
            b.append("έμαθε ").append(k).append(": ομοιότητα");
            java.util.List<float[]> p = v.prints.get(k);
            for (int i = 0; i < p.size(); i++) for (int j = i + 1; j < p.size(); j++)
                b.append(String.format(Locale.US, " %.2f", Engine.best(p.get(i), java.util.Collections.singletonList(p.get(j)))));
            b.append('\n');
        }
        b.append("--- ημερολόγιο ---\n");
        synchronized (lines) { for (String s : lines) b.append(s).append('\n'); }
        return b.toString();
    }
}
