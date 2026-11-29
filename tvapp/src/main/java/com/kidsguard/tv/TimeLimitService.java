package com.kidsguard.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/**
 * 常驻前台服务：每 15 秒刷新一次白名单应用当日前台时长；
 * 达到上限时弹出 TimeUpActivity，并阻止白名单应用继续被启动（软管控）。
 */
public class TimeLimitService extends Service {

    public static final String ACTION_CONFIG_CHANGED = "com.kidsguard.tv.CONFIG_CHANGED";
    public static final String ACTION_UNLOCK = "com.kidsguard.tv.UNLOCK";
    public static final String ACTION_TIME_UP = "com.kidsguard.tv.TIME_UP";
    public static final String ACTION_SHOW_USAGE = "com.kidsguard.tv.SHOW_USAGE";
    public static final String EXTRA_MINUTES = "minutes";

    private static final String TAG = "KGTimeLimit";
    private static final String CHANNEL_ID = "kidsguard_guard";
    private static final long TICK_MS = 15_000L;

    private ConfigStore store;
    private UsageTracker tracker;
    private Handler handler;
    private boolean timeUpShown = false;
    private final AppOpsReceiver unlockReceiver = new AppOpsReceiver();

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                refreshUsage();
                checkLimit();
            } catch (Throwable t) {
                Log.w(TAG, "tick failed", t);
            }
            handler.postDelayed(this, TICK_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        store = new ConfigStore(this);
        tracker = new UsageTracker(this);
        handler = new Handler(Looper.getMainLooper());
        startAsForeground();
        IntentFilter unlockFilter = new IntentFilter(ACTION_UNLOCK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(unlockReceiver, unlockFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(unlockReceiver, unlockFilter);
        }
        handler.post(tick);
    }

    private class AppOpsReceiver extends android.content.BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (ACTION_UNLOCK.equals(intent.getAction())) {
                int min = intent.getIntExtra(EXTRA_MINUTES, 10);
                store.addExtraMinutes(min);
                store.setLastBumpMs(System.currentTimeMillis());
                timeUpShown = false;
                dismissTimeUp();
                refreshUsage();
            }
        }
    }

    private void refreshUsage() {
        store.rolloverIfNeeded();
        long precise = tracker.queryTodayForegroundMs(store.getWhitelist());
        if (precise >= 0L) {
            store.setAppUsageMs(precise);
        }
        // 无 UsageStats 权限时不做任何累加：会话时长由 MainActivity 在
        // 用户"回到桌面"时结算（settleSession），避免后台提前结算导致少计时。
    }

    private void checkLimit() {
        store.rolloverIfNeeded();
        long used = store.getUsageMs();
        // 无 UsageStats 权限：把正在进行的会话时长计入判断，
        // 这样即使孩子还没回到桌面，到点也能及时弹出提示。
        if (!tracker.hasUsageAccess()) {
            long sessionStart = store.getSessionStartMs();
            if (sessionStart > 0L) {
                used += Math.max(0L, System.currentTimeMillis() - sessionStart);
            }
        }
        long limit = store.getLimitMs();
        if (limit <= 0L) return;

        if (used >= limit) {
            if (!timeUpShown) {
                timeUpShown = true;
                showTimeUp();
            }
            // 软管控：不强制杀进程，由 TimeUpActivity 覆盖在应用之上；
            // 同时阻止从桌面再次启动白名单应用由 MainActivity 判断。
        } else if (timeUpShown && used < limit * 0.9) {
            timeUpShown = false;
        }
    }

    private void showTimeUp() {
        Intent i = new Intent(this, TimeUpActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "cannot show time-up", t);
        }
        // 通知播放器立即停止，防止提示页关闭后视频继续播放
        sendBroadcast(new Intent(ACTION_TIME_UP));
        sendBroadcast(new Intent(MainActivity.ACTION_REFRESH));
    }

    private void dismissTimeUp() {
        sendBroadcast(new Intent(TimeUpActivity.ACTION_DISMISS));
        sendBroadcast(new Intent(MainActivity.ACTION_REFRESH));
    }

    private void startAsForeground() {
        Intent intent = new Intent(this, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent, flags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "儿童守护", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        Notification n = builder
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("儿童守护运行中")
                .setContentText("正在统计观看时长")
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        startForeground(1001, n);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tick);
        try {
            unregisterReceiver(unlockReceiver);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
