package com.nowplaying.widget;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;

import java.util.List;

/**
 * Holds notification access, which is what lets us see Spotify's media session.
 * Tracks that session and re-renders the widget whenever the track or play state changes.
 */
public class MediaListener extends NotificationListenerService {
    static final String SPOTIFY = "com.spotify.music";

    private static MediaController current;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable push = () -> NowPlayingWidget.render(this);
    private MediaSessionManager sessions;

    /**
     * Safety net: if a callback is ever missed (session swapped, listener dropped for a while),
     * re-find Spotify's session and redraw when anything differs. Cheap: it draws only on change.
     */
    private static final long POLL_MS = 5000;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            resync();
            NowPlayingWidget.refresh(MediaListener.this);
            handler.postDelayed(this, POLL_MS);
        }
    };

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { schedule(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) {
            // Media callbacks let an app start a foreground service from the background.
            KeepAliveService.start(MediaListener.this);
            schedule();
        }
        // Not attach(null): a replacement session may already be attached, and this must not drop it.
        @Override public void onSessionDestroyed() { resync(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener onSessions = this::attach;

    static ComponentName component(Context ctx) {
        return new ComponentName(ctx, MediaListener.class);
    }

    static boolean hasAccess(Context ctx) {
        return ctx.getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(component(ctx));
    }

    /** Spotify's media session, or null if Spotify has none (or we lack access). */
    static MediaController controller(Context ctx) {
        MediaController c = current;
        if (c != null) return c;
        if (!hasAccess(ctx)) return null;
        try {
            return pick(ctx.getSystemService(MediaSessionManager.class)
                    .getActiveSessions(component(ctx)));
        } catch (SecurityException e) {
            return null;
        }
    }

    private static MediaController pick(List<MediaController> list) {
        if (list != null) {
            for (MediaController c : list) {
                if (SPOTIFY.equals(c.getPackageName())) return c;
            }
        }
        return null;
    }

    @Override public void onListenerConnected() {
        sessions = getSystemService(MediaSessionManager.class);
        try {
            sessions.addOnActiveSessionsChangedListener(onSessions, component(this), handler);
            attach(sessions.getActiveSessions(component(this)));
        } catch (SecurityException e) {
            attach(null);
        }
        watchScreen(true);
        KeepAliveService.start(this);
        handler.removeCallbacks(poll);
        handler.postDelayed(poll, POLL_MS);
    }

    @Override public void onListenerDisconnected() {
        handler.removeCallbacks(poll);
        watchScreen(false);
        if (sessions != null) sessions.removeOnActiveSessionsChangedListener(onSessions);
        attach(null);
        // Android can drop a listener (battery management, process restarts); ask to be bound again.
        try {
            requestRebind(component(this));
        } catch (RuntimeException ignored) {
            // Access was revoked: nothing to rebind.
        }
    }

    /** Screen turning on: re-find the session and redraw before the user even unlocks. */
    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            resync();
            schedule();
        }
    };
    private boolean screenOnRegistered;

    private void watchScreen(boolean on) {
        if (on == screenOnRegistered) return;
        if (on) {
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOn, f, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenOn, f);
        } else {
            unregisterReceiver(screenOn);
        }
        screenOnRegistered = on;
    }

    private void resync() {
        if (sessions == null) return;
        try {
            attach(sessions.getActiveSessions(component(this)));
        } catch (SecurityException ignored) {
            // Access revoked; onListenerDisconnected follows.
        }
    }

    private void attach(List<MediaController> list) {
        MediaController next = pick(list);
        MediaController old = current;
        if (old != null && next != null && old.getSessionToken().equals(next.getSessionToken())) return;
        if (old != null) old.unregisterCallback(callback);
        current = next;
        if (next != null) next.registerCallback(callback, handler);
        schedule();
    }

    /** Spotify fires several callbacks per track change; coalesce them into one render. */
    private void schedule() {
        handler.removeCallbacks(push);
        handler.postDelayed(push, 60);
    }
}
