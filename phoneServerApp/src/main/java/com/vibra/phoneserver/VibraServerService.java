package com.vibra.phoneserver;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.IBinder;

/**
 * Android 7.0 (API 24) compatible persistent background music server service.
 * Uses START_STICKY, classic startForeground() without requiring Android 8+
 * NotificationChannels, and monitors network changes to reconnect cleanly.
 */
public class VibraServerService extends Service {

    static final String KEY_SERVER_RUNNING = "server_enabled";
    private static final int NOTIFICATION_ID = 3401;
    private static final String CHANNEL_ID = "vibra_phone_server";

    private StorageManagerHelper storage;
    private ServerDatabaseHelper dbHelper;
    private MediaIndexer indexer;
    private RelayConnectionManager relayManager;
    private boolean started = false;

    private final BroadcastReceiver netReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (relayManager != null) {
                relayManager.reconnectAfterNetworkChange();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        storage = new StorageManagerHelper(this);
        dbHelper = new ServerDatabaseHelper(this);
        indexer = new MediaIndexer(this, storage, dbHelper);
        relayManager = new RelayConnectionManager(this, storage, dbHelper, indexer, new RelayConnectionManager.StatusListener() {
            @Override
            public void onStatusChanged(String status) {
                updateNotification(status);
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!started) {
            started = true;
            getSharedPreferences(StorageManagerHelper.PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_SERVER_RUNNING, true)
                    .apply();
            startForeground(NOTIFICATION_ID, buildNotification("Starting VIBRA Music Server..."));
            try {
                registerReceiver(netReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
            } catch (RuntimeException ignored) {}
            storage.cleanupTempFiles(24L * 60L * 60L * 1000L);
            relayManager.start();
        }
        return START_STICKY;
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(text));
        }
    }

    private Notification buildNotification(String text) {
        Intent launch = new Intent(this, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, launch, flags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(new NotificationChannel(
                        CHANNEL_ID,
                        "VIBRA Music Server",
                        NotificationManager.IMPORTANCE_LOW
                ));
            }
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
            builder.setPriority(Notification.PRIORITY_LOW);
        }

        return builder
                .setContentTitle("VIBRA Music Server")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        started = false;
        try { unregisterReceiver(netReceiver); } catch (RuntimeException ignored) {}
        if (relayManager != null) relayManager.shutdown();
        if (dbHelper != null) dbHelper.close();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    static void startServer(Context context) {
        Intent intent = new Intent(context, VibraServerService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    static void stopServer(Context context) {
        context.getSharedPreferences(StorageManagerHelper.PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SERVER_RUNNING, false)
                .apply();
        context.stopService(new Intent(context, VibraServerService.class));
    }
}
