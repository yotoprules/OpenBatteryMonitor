package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Carries on monitoring after the phone restarts or the app is updated, if that is switched on, and wakes it for each look. */
public class BootReceiver extends BroadcastReceiver {
    static final String CHECK = "org.openbm.monitor.CHECK";

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (CHECK.equals(a) && MonitorService.me != null) { MonitorService.me.check("time to look"); return; }
        if (!CHECK.equals(a) && !Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        if (Config.load(c).optBoolean("background", true) && Config.shouldRun(c)) {
            Compat.startForegroundService(c, new Intent(c, MonitorService.class));
        }
    }
}
