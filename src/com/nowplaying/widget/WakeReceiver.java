package com.nowplaying.widget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.service.notification.NotificationListenerService;

/**
 * Runs when the phone is unlocked. If Android dropped the notification listener while the phone
 * sat idle (a long drive, say), ask for it back and redraw the widget with the current song.
 */
public class WakeReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        KeepAliveService.start(ctx); // after boot or an app update, and as a retry on unlock
        try {
            NotificationListenerService.requestRebind(MediaListener.component(ctx));
        } catch (RuntimeException ignored) {
            // Access not granted: nothing to rebind.
        }
        NowPlayingWidget.render(ctx);
    }
}
