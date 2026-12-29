package com.vibra.compattest;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Restarts the compatibility heartbeat service after reboot when enabled by the user.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            SharedPreferences prefs = context.getSharedPreferences(CompatHeartbeatService.PREFS_NAME, Context.MODE_PRIVATE);
            boolean enabled = prefs.getBoolean(CompatHeartbeatService.KEY_SERVICE_ENABLED, false);
            if (enabled) {
                boolean wakeLock = prefs.getBoolean(CompatHeartbeatService.KEY_WAKE_LOCK, false);
                CompatHeartbeatService.startCompatService(context, wakeLock);
            }
        }
    }
}
