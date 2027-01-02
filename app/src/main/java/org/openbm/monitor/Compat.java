package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * Calls that are newer than the API 23 library this project can be compiled against. They are all
 * public Android APIs; reflection only avoids needing a newer SDK at build time.
 */
final class Compat {
    static final int TYPE_LOCATION = 8, TYPE_CONNECTED_DEVICE = 16;

    private Compat() {}

    /** Before Android 8 there are no channels, and each notification says itself how loud it is. */
    static boolean channels() { return Build.VERSION.SDK_INT >= 26; }

    static void channel(Context c, String id, String name, String about, int importance) {
        if (!channels()) return;
        try {
            Class<?> k = Class.forName("android.app.NotificationChannel");
            Object ch = k.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance(id, name, importance);
            k.getMethod("setDescription", String.class).invoke(ch, about);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationManager.class.getMethod("createNotificationChannel", k).invoke(nm, ch);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("deprecation")
    static Notification.Builder builder(Context c, String channel) {
        if (!channels()) {
            boolean loud = channel.equals("alarm");
            return new Notification.Builder(c).setShowWhen(!channel.equals("monitor"))
                    .setPriority(loud ? Notification.PRIORITY_HIGH : Notification.PRIORITY_LOW)
                    .setDefaults(loud ? Notification.DEFAULT_ALL : 0);
        }
        try {
            return Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(c, channel);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void startForegroundService(Context c, Intent i) {
        if (Build.VERSION.SDK_INT < 26) { c.startService(i); return; }
        try {
            Context.class.getMethod("startForegroundService", Intent.class).invoke(c, i);
        } catch (Exception e) {
            android.util.Log.w("OpenBM", "could not start monitoring", e.getCause());
        }
    }

    /** False when Android refuses that kind of foreground service. */
    static boolean startForeground(Service s, int id, Notification n, int type) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                Service.class.getMethod("startForeground", int.class, Notification.class, int.class)
                        .invoke(s, id, n, type);
            } else {
                s.startForeground(id, n);
            }
            return true;
        } catch (Exception e) {
            android.util.Log.w("OpenBM", "foreground type " + type, e.getCause());
            return false;
        }
    }

    static boolean has(Context c, String permission) {
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean canUseBluetooth(Context c) {
        if (Build.VERSION.SDK_INT >= 31) {
            return has(c, "android.permission.BLUETOOTH_SCAN") && has(c, "android.permission.BLUETOOTH_CONNECT");
        }
        return has(c, "android.permission.ACCESS_FINE_LOCATION");
    }
}
