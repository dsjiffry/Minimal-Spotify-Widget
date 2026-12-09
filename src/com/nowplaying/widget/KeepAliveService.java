package com.nowplaying.widget;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Keeps the widget's process out of Android's app freezer. Without it the process is frozen
 * after a while with the screen off, and then misses every track change until something wakes it,
 * so the widget is stale when you unlock. The notification is silent and minimised.
 */
public class KeepAliveService extends Service {
    private static final String CHANNEL = "keepalive";
    private static final int ID = 1;

    /** Safe to call any time; Android may refuse a background start, and a later call retries. */
    static void start(Context ctx) {
        if (!MediaListener.hasAccess(ctx)) return;
        try {
            ctx.startForegroundService(new Intent(ctx, KeepAliveService.class));
        } catch (RuntimeException ignored) {
            // Not allowed from the background right now.
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!MediaListener.hasAccess(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, getString(R.string.keepalive_channel), NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_play)
                .setContentTitle(getString(R.string.keepalive_title))
                .setContentText(getString(R.string.keepalive_text))
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ID, n);
        }
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
