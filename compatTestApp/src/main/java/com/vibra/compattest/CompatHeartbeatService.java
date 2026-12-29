package com.vibra.compattest;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * API 24-compatible persistent background heartbeat service.
 * Uses START_STICKY, classic startForeground() without requiring Android 8+
 * NotificationChannels (guarded cleanly for newer test devices), and an optional
 * partial WakeLock to test Funtouch OS 3.2 screen-off survival.
 */
public class CompatHeartbeatService extends Service {

    static final String PREFS_NAME = "vibra_compat_prefs";
    static final String KEY_SERVICE_ENABLED = "service_enabled";
    static final String KEY_HEARTBEAT_COUNT = "heartbeat_count";
    static final String KEY_STARTED_AT = "service_started_at";
    static final String KEY_LAST_BEAT_AT = "service_last_beat_at";
    static final String KEY_MAX_GAP_MS = "service_max_gap_ms";
    static final String KEY_WAKE_LOCK = "service_use_wakelock";
    static final String KEY_LAST_LOG = "service_last_log";
    static final String EXTRA_USE_WAKELOCK = "use_wakelock";

    private static final int NOTIFICATION_ID = 2401;
    private static final String CHANNEL_ID = "vibra_compat_heartbeat";
    private static final long TICK_INTERVAL_MS = 10_000L;

    private Handler handler;
    private PowerManager.WakeLock wakeLock;
    private boolean running = false;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            recordBeat();
            handler.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        boolean useWakeLock = intent != null && intent.hasExtra(EXTRA_USE_WAKELOCK)
                ? intent.getBooleanExtra(EXTRA_USE_WAKELOCK, false)
                : prefs.getBoolean(KEY_WAKE_LOCK, false);

        long now = System.currentTimeMillis();
        if (!running) {
            running = true;
            prefs.edit()
                    .putBoolean(KEY_SERVICE_ENABLED, true)
                    .putBoolean(KEY_WAKE_LOCK, useWakeLock)
                    .putLong(KEY_STARTED_AT, now)
                    .putLong(KEY_HEARTBEAT_COUNT, 0L)
                    .putLong(KEY_LAST_BEAT_AT, now)
                    .putLong(KEY_MAX_GAP_MS, 0L)
                    .putString(KEY_LAST_LOG, "Service started at " + formatTime(now) + " (WakeLock=" + useWakeLock + ")")
                    .apply();

            startForeground(NOTIFICATION_ID, buildNotification("Running — waiting for first beat"));
            if (useWakeLock) {
                acquireWakeLock();
            }
            handler.postDelayed(tickRunnable, TICK_INTERVAL_MS);
        }
        return START_STICKY;
    }

    private void recordBeat() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long prev = prefs.getLong(KEY_LAST_BEAT_AT, now);
        long gap = Math.max(0L, now - prev);
        long maxGap = Math.max(prefs.getLong(KEY_MAX_GAP_MS, 0L), gap);
        long count = prefs.getLong(KEY_HEARTBEAT_COUNT, 0L) + 1L;
        String summary = "Beat #" + count + " at " + formatTime(now) + " (gap " + (gap / 1000L) + "s, max " + (maxGap / 1000L) + "s)";
        prefs.edit()
                .putLong(KEY_HEARTBEAT_COUNT, count)
                .putLong(KEY_LAST_BEAT_AT, now)
                .putLong(KEY_MAX_GAP_MS, maxGap)
                .putString(KEY_LAST_LOG, summary)
                .apply();

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(summary));
        }
    }

    private Notification buildNotification(String text) {
        Intent launch = new Intent(this, MainActivity.class);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, launch, piFlags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "VIBRA Compatibility Test",
                        NotificationManager.IMPORTANCE_LOW
                );
                nm.createNotificationChannel(ch);
            }
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            // Classic API 24/25 notification builder (no NotificationChannel required on Android 7.0)
            builder = new Notification.Builder(this);
            builder.setPriority(Notification.PRIORITY_LOW);
        }

        return builder
                .setContentTitle("VIBRA Compat Service (START_STICKY)")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void acquireWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && wakeLock == null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vibra:compat_heartbeat");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(30 * 60 * 1000L); // Safety cap: 30 minutes max during test
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null) {
            try {
                if (wakeLock.isHeld()) wakeLock.release();
            } catch (RuntimeException ignored) {}
            wakeLock = null;
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        if (handler != null) {
            handler.removeCallbacks(tickRunnable);
        }
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    static void startCompatService(Context context, boolean useWakeLock) {
        Intent intent = new Intent(context, CompatHeartbeatService.class);
        intent.putExtra(EXTRA_USE_WAKELOCK, useWakeLock);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    static void stopCompatService(Context context) {
        context.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SERVICE_ENABLED, false)
                .apply();
        context.stopService(new Intent(context, CompatHeartbeatService.class));
    }

    static String formatTime(long ms) {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(ms));
    }
}
