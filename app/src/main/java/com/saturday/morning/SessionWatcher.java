package com.saturday.morning;

import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.service.notification.NotificationListenerService;

import java.util.List;

/** Having this listener enabled is what lets the app read other apps' playback state (playing / stopped / gone). */
public class SessionWatcher extends NotificationListenerService {

    /** The active media session of this package, or null (none, or the permission isn't granted). */
    static MediaController find(Context ctx, String pkg) {
        try {
            MediaSessionManager m = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> all = m.getActiveSessions(new ComponentName(ctx, SessionWatcher.class));
            for (MediaController c : all) if (pkg.equals(c.getPackageName())) return c;
        } catch (SecurityException ignored) { }
        return null;
    }

    static boolean enabled(Context ctx) {
        try {
            MediaSessionManager m = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            m.getActiveSessions(new ComponentName(ctx, SessionWatcher.class));
            return true;
        } catch (SecurityException e) { return false; }
    }
}
