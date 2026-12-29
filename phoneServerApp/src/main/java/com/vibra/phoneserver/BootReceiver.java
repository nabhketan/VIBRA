package com.vibra.phoneserver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            boolean enabled = context.getSharedPreferences(StorageManagerHelper.PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(VibraServerService.KEY_SERVER_RUNNING, false);
            if (enabled) {
                VibraServerService.startServer(context);
            }
        }
    }
}
