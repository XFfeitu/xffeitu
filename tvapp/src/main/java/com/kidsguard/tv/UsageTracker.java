package com.kidsguard.tv;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;

import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 统计"白名单应用在前台的总时长"。
 *
 * 主路径：UsageStatsManager 遍历当天 UsageEvents，按 APP_FOREGROUND / APP_BACKGROUND
 *        成对计算每个白名单包的前台毫秒数。需要 PACKAGE_USAGE_STATS 权限
 *        （ADB: pm grant com.kidsguard.tv android.permission.PACKAGE_USAGE_STATS）。
 * 兜底：无权限时由 MainActivity 在离开/返回桌面时用 ConfigStore 的会话计时累加。
 */
public class UsageTracker {

    private final Context context;

    public UsageTracker(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean hasUsageAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return false;
        AppOpsManager aom = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
        if (aom == null) return false;
        try {
            int mode;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                mode = aom.unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(), context.getPackageName());
            } else {
                mode = aom.checkOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(), context.getPackageName());
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 返回当天白名单应用前台总毫秒数；无权限或读取失败时返回 -1，由调用方切换兜底方案。
     */
    public long queryTodayForegroundMs(Set<String> whitelist) {
        if (whitelist == null || whitelist.isEmpty()) return 0L;
        if (!hasUsageAccess()) return -1L;

        try {
            UsageStatsManager usm = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return -1L;

            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, 0);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            long start = c.getTimeInMillis();
            long now = System.currentTimeMillis();

            UsageEvents events = usm.queryEvents(start, now);
            if (events == null) return -1L;

            Map<String, Long> openAt = new HashMap<>();
            long total = 0L;
            UsageEvents.Event e = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(e);
                String pkg = e.getPackageName();
                if (pkg == null || !whitelist.contains(pkg)) continue;

                if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    openAt.put(pkg, e.getTimeStamp());
                } else if (e.getEventType() == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                    Long begin = openAt.remove(pkg);
                    if (begin != null) {
                        total += Math.max(0L, e.getTimeStamp() - begin);
                    }
                }
            }
            // 仍在前台的会话按"现在"结算
            long nowMs = System.currentTimeMillis();
            for (Map.Entry<String, Long> entry : openAt.entrySet()) {
                total += Math.max(0L, nowMs - entry.getValue());
            }
            return total;
        } catch (Throwable t) {
            return -1L;
        }
    }

    /** 取设备上所有可启动的应用，供手机端勾选白名单。 */
    public Map<String, String> listLaunchableApps() {
        Map<String, String> result = new HashMap<>();
        PackageManager pm = context.getPackageManager();
        java.util.List<android.content.pm.ResolveInfo> candidates = new java.util.ArrayList<>();
        candidates.addAll(pm.queryIntentActivities(
                new android.content.Intent(android.content.Intent.ACTION_MAIN)
                        .addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0));
        candidates.addAll(pm.queryIntentActivities(
                new android.content.Intent(android.content.Intent.ACTION_MAIN)
                        .addCategory("android.intent.category.LEANBACK_LAUNCHER"), 0));
        for (android.content.pm.ResolveInfo ri : candidates) {
            try {
                String pkg = ri.activityInfo.packageName;
                ApplicationInfo ai = ri.activityInfo.applicationInfo;
                if (ai == null) continue;
                String label = String.valueOf(pm.getApplicationLabel(ai));
                result.put(pkg, label);
            } catch (Throwable ignored) {
            }
        }
        return result;
    }
}
