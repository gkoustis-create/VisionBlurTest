package gr.visionblur.test;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.IBinder;
import android.view.View;
import android.view.WindowManager;

public class OverlayService extends Service {

    public static final String ACTION_STOP = "gr.visionblur.test.STOP";
    public static final String EXTRA_RADIUS = "radius";
    private static final String CHANNEL_ID = "blur_overlay";

    private WindowManager windowManager;
    private View overlayView;
    private WindowManager.LayoutParams params;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        startForegroundWithNotification();

        int radius = intent != null ? intent.getIntExtra(EXTRA_RADIUS, 40) : 40;
        showOrUpdateOverlay(radius);
        return START_STICKY;
    }

    private void startForegroundWithNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Θόλωμα οθόνης", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(channel);

        Intent stopIntent = new Intent(this, OverlayService.class);
        stopIntent.setAction(ACTION_STOP);
        android.app.PendingIntent stopPending = android.app.PendingIntent.getService(
                this, 0, stopIntent,
                android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);

        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Το θόλωμα οθόνης είναι ενεργό")
                .setContentText("Πάτα για να το σταματήσεις")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentIntent(stopPending)
                .setOngoing(true)
                .build();

        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
    }

    private void showOrUpdateOverlay(int radius) {
        if (windowManager == null) {
            windowManager = getSystemService(WindowManager.class);
        }

        if (overlayView == null) {
            overlayView = new View(this);
            overlayView.setBackgroundColor(0x00000000);

            params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_BLUR_BEHIND,
                    PixelFormat.TRANSLUCENT);
            params.setBlurBehindRadius(radius);

            windowManager.addView(overlayView, params);
        } else {
            params.setBlurBehindRadius(radius);
            windowManager.updateViewLayout(overlayView, params);
        }
    }

    @Override
    public void onDestroy() {
        if (overlayView != null && windowManager != null) {
            windowManager.removeView(overlayView);
            overlayView = null;
        }
        super.onDestroy();
    }
}
