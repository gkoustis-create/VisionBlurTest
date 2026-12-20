package gr.visionblur.test;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class MainActivity extends Activity {

    private static final int MAX_RADIUS = 150;

    private TextView statusText;
    private TextView radiusText;
    private SeekBar seekBar;
    private boolean running = false;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("blur", MODE_PRIVATE);

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        int pad = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad * 2, pad, pad);

        TextView title = new TextView(this);
        title.setText("Τεστ θολώματος οθόνης");
        title.setTextSize(22);
        root.addView(title);

        statusText = new TextView(this);
        statusText.setTextSize(15);
        statusText.setPadding(0, pad, 0, pad);
        root.addView(statusText);

        Button permButton = new Button(this);
        permButton.setText("1. Δώσε άδεια «Εμφάνιση πάνω από άλλες εφαρμογές»");
        permButton.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });
        root.addView(permButton);

        radiusText = new TextView(this);
        radiusText.setTextSize(16);
        radiusText.setPadding(0, pad, 0, 0);
        root.addView(radiusText);

        seekBar = new SeekBar(this);
        seekBar.setMax(MAX_RADIUS);
        seekBar.setProgress(prefs.getInt("radius", 40));
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                prefs.edit().putInt("radius", progress).apply();
                updateRadiusText();
                if (running) {
                    sendRadius(progress);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        root.addView(seekBar);

        Button startButton = new Button(this);
        startButton.setText("2. Ενεργοποίηση θολώματος");
        startButton.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                statusText.setText("Πρώτα δώσε την άδεια με το κουμπί 1.");
                return;
            }
            running = true;
            sendRadius(seekBar.getProgress());
            refreshStatus();
        });
        root.addView(startButton);

        Button stopButton = new Button(this);
        stopButton.setText("Απενεργοποίηση");
        stopButton.setOnClickListener(v -> {
            running = false;
            Intent intent = new Intent(this, OverlayService.class);
            intent.setAction(OverlayService.ACTION_STOP);
            startService(intent);
            refreshStatus();
        });
        root.addView(stopButton);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        updateRadiusText();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void sendRadius(int radius) {
        Intent intent = new Intent(this, OverlayService.class);
        intent.putExtra(OverlayService.EXTRA_RADIUS, radius);
        startForegroundService(intent);
    }

    private void updateRadiusText() {
        radiusText.setText("Ένταση θολώματος: " + seekBar.getProgress() + " (0 έως " + MAX_RADIUS + ")");
    }

    private void refreshStatus() {
        WindowManager wm = getSystemService(WindowManager.class);
        boolean blurSupported = wm.isCrossWindowBlurEnabled();
        boolean permission = Settings.canDrawOverlays(this);

        String s = "Άδεια overlay: " + (permission ? "ΝΑΙ" : "ΟΧΙ")
                + "\nΤο κινητό επιτρέπει θόλωμα πίσω από παράθυρα: " + (blurSupported ? "ΝΑΙ" : "ΟΧΙ")
                + "\nΘόλωμα τώρα: " + (running ? "ΕΝΕΡΓΟ" : "κλειστό");
        if (!blurSupported) {
            s += "\n\n(Αν γράφει ΟΧΙ, κλείσε την εξοικονόμηση μπαταρίας και δοκίμασε ξανά.)";
        }
        statusText.setText(s);
    }
}
