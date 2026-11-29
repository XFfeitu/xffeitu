package com.kidsguard.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 配置与每日使用量的持久化。配置文件：kidsguard.xml
 *
 * 时长分两路累计，避免互相覆盖：
 *  - app_usage_ms   ：白名单儿童 App 的前台时长（UsageStats 精确值，或会话兜底累加）
 *  - video_usage_ms ：本方案自建播放器播放 U 盘/推送视频的时长（增量累加）
 *  getUsageMs() 返回二者之和。视频播放时前台是电视端自身，不在儿童 App 白名单内，
 *  因此两路不会重复计时。
 */
public class ConfigStore {

    private static final String PREF = "kidsguard";
    private static final String K_WHITELIST = "whitelist";
    private static final String K_VIDEO_WHITELIST = "video_whitelist";
    private static final String K_DAILY_LIMIT = "daily_limit_min";
    private static final String K_PIN = "pin";
    private static final String K_USAGE_DATE = "usage_date";
    private static final String K_APP_USAGE_MS = "app_usage_ms";
    private static final String K_VIDEO_USAGE_MS = "video_usage_ms";
    private static final String K_EXTRA_MS = "extra_ms";
    private static final String K_LAST_BUMP = "last_bump_ms";
    private static final String K_SESSION_START = "session_start_ms";

    private final SharedPreferences sp;

    public ConfigStore(Context context) {
        sp = context.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    // ---------- 应用白名单 ----------

    public Set<String> getWhitelist() {
        return new HashSet<>(sp.getStringSet(K_WHITELIST, new HashSet<>()));
    }

    // ---------- 视频白名单（存视频 key） ----------

    public Set<String> getVideoWhitelist() {
        return new HashSet<>(sp.getStringSet(K_VIDEO_WHITELIST, new HashSet<>()));
    }

    public int getDailyLimitMinutes() {
        return sp.getInt(K_DAILY_LIMIT, 60);
    }

    public String getPin() {
        return sp.getString(K_PIN, "1234");
    }

    /** 手机端下发的完整配置。 */
    public synchronized void applyConfig(Set<String> whitelist, Set<String> videoWhitelist,
                                         int dailyLimitMinutes, String pin) {
        sp.edit()
                .putStringSet(K_WHITELIST, new HashSet<>(whitelist))
                .putStringSet(K_VIDEO_WHITELIST, new HashSet<>(videoWhitelist))
                .putInt(K_DAILY_LIMIT, Math.max(1, dailyLimitMinutes))
                .putString(K_PIN, pin == null || pin.length() == 0 ? "1234" : pin)
                .apply();
    }

    public JSONObject configJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("whitelist", sortedArray(getWhitelist()));
        o.put("video_whitelist", sortedArray(getVideoWhitelist()));
        o.put("daily_limit_min", getDailyLimitMinutes());
        return o;
    }

    public void applyConfigJson(JSONObject obj) throws JSONException {
        applyConfig(
                parseSet(obj.optJSONArray("whitelist")),
                parseSet(obj.optJSONArray("video_whitelist")),
                obj.optInt("daily_limit_min", getDailyLimitMinutes()),
                obj.optString("pin", getPin())
        );
    }

    private static Set<String> parseSet(JSONArray arr) throws JSONException {
        Set<String> set = new HashSet<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) set.add(arr.getString(i));
        }
        return set;
    }

    private static JSONArray sortedArray(Set<String> set) {
        List<String> list = new ArrayList<>(set);
        java.util.Collections.sort(list);
        JSONArray arr = new JSONArray();
        for (String s : list) arr.put(s);
        return arr;
    }

    // ---------- 每日用量 ----------

    private String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
    }

    /** 跨日清零当日所有用量与追加时长。 */
    public synchronized void rolloverIfNeeded() {
        String date = sp.getString(K_USAGE_DATE, "");
        if (!today().equals(date)) {
            sp.edit()
                    .putString(K_USAGE_DATE, today())
                    .putLong(K_APP_USAGE_MS, 0L)
                    .putLong(K_VIDEO_USAGE_MS, 0L)
                    .putLong(K_EXTRA_MS, 0L)
                    .putLong(K_SESSION_START, 0L)
                    .apply();
        }
    }

    /** 当日总用量 = 应用时长 + 视频时长。 */
    public long getUsageMs() {
        rolloverIfNeeded();
        return sp.getLong(K_APP_USAGE_MS, 0L) + sp.getLong(K_VIDEO_USAGE_MS, 0L);
    }

    public long getAppUsageMs() {
        rolloverIfNeeded();
        return sp.getLong(K_APP_USAGE_MS, 0L);
    }

    public long getVideoUsageMs() {
        rolloverIfNeeded();
        return sp.getLong(K_VIDEO_USAGE_MS, 0L);
    }

    /** UsageStats/会话兜底写入的"应用时长"设定值，只增不减。 */
    public synchronized void setAppUsageMs(long ms) {
        rolloverIfNeeded();
        long cur = sp.getLong(K_APP_USAGE_MS, 0L);
        if (ms > cur) sp.edit().putLong(K_APP_USAGE_MS, ms).apply();
    }

    /** 会话结算写入的"应用时长"增量。 */
    public synchronized void addAppUsageMs(long deltaMs) {
        rolloverIfNeeded();
        if (deltaMs <= 0) return;
        sp.edit().putLong(K_APP_USAGE_MS, sp.getLong(K_APP_USAGE_MS, 0L) + deltaMs).apply();
    }

    /** 自建播放器播放视频的时长增量。 */
    public synchronized void addVideoUsageMs(long deltaMs) {
        rolloverIfNeeded();
        if (deltaMs <= 0) return;
        sp.edit().putLong(K_VIDEO_USAGE_MS, sp.getLong(K_VIDEO_USAGE_MS, 0L) + deltaMs).apply();
    }

    public long getExtraMs() {
        rolloverIfNeeded();
        return sp.getLong(K_EXTRA_MS, 0L);
    }

    public synchronized void addExtraMinutes(int minutes) {
        rolloverIfNeeded();
        sp.edit().putLong(K_EXTRA_MS, sp.getLong(K_EXTRA_MS, 0L) + minutes * 60_000L).apply();
    }

    public long getLastBumpMs() {
        return sp.getLong(K_LAST_BUMP, 0L);
    }

    public void setLastBumpMs(long t) {
        sp.edit().putLong(K_LAST_BUMP, t).apply();
    }

    public long getLimitMs() {
        return getDailyLimitMinutes() * 60_000L + getExtraMs();
    }

    // ---------- 无 UsageStats 权限时的会话兜底计时 ----------

    public long getSessionStartMs() {
        return sp.getLong(K_SESSION_START, 0L);
    }

    public void markSessionStart() {
        sp.edit().putLong(K_SESSION_START, System.currentTimeMillis()).apply();
    }

    public long settleSession() {
        long start = sp.getLong(K_SESSION_START, 0L);
        if (start <= 0L) return 0L;
        long delta = Math.max(0L, System.currentTimeMillis() - start);
        sp.edit().putLong(K_SESSION_START, 0L).apply();
        if (delta > 0L) addAppUsageMs(delta);
        return delta;
    }
}
