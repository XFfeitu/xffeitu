package com.kidsguard.tv;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.GridView;
import android.widget.RadioGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 电视端儿童桌面：只显示家长勾选的应用与视频。 */
public class MainActivity extends Activity {

    public static final String ACTION_REFRESH = "com.kidsguard.tv.REFRESH";

    private static final String TAG = "KGMain";

    private ConfigStore store;
    private UsageTracker tracker;
    private AppAdapter appAdapter;
    private VideoAdapter videoAdapter;
    private TextView tvUsage;
    private TextView tvHint;
    private TextView tvEmptyVideos;
    private GridView gridApps;
    private GridView gridVideos;
    private Handler handler;
    private LanServer lanServer;
    private DiscoveryResponder discovery;

    private final BroadcastReceiver refreshReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            render();
        }
    };

    private final Runnable refreshTick = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, 20_000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new ConfigStore(this);
        tracker = new UsageTracker(this);
        handler = new Handler(Looper.getMainLooper());

        tvUsage = findViewById(R.id.tv_usage);
        tvHint = findViewById(R.id.tv_hint);
        tvEmptyVideos = findViewById(R.id.tv_empty_videos);
        gridApps = findViewById(R.id.grid_apps);
        gridVideos = findViewById(R.id.grid_videos);

        appAdapter = new AppAdapter(this);
        videoAdapter = new VideoAdapter(this);
        gridApps.setAdapter(appAdapter);
        gridVideos.setAdapter(videoAdapter);

        gridApps.setOnItemClickListener((parent, view, position, id) ->
                launchApp((String) appAdapter.getItem(position)));
        gridVideos.setOnItemClickListener((parent, view, position, id) -> {
            VideoItem item = videoAdapter.getItem(position);
            if (item != null) playVideo(item);
        });

        ((RadioGroup) findViewById(R.id.tabs)).setOnCheckedChangeListener((group, checkedId) -> {
            boolean apps = checkedId == R.id.tab_apps;
            gridApps.setVisibility(apps ? View.VISIBLE : View.GONE);
            gridVideos.setVisibility(apps ? View.GONE : View.VISIBLE);
            tvEmptyVideos.setVisibility(apps ? View.GONE : View.VISIBLE);
            (apps ? gridApps : gridVideos).requestFocus();
        });

        startGuardServices();
        render();
    }

    private void startGuardServices() {
        try {
            startForegroundService(new Intent(this, TimeLimitService.class));
        } catch (Throwable t) {
            startService(new Intent(this, TimeLimitService.class));
        }
        if (lanServer == null || !lanServer.isAlive()) {
            lanServer = new LanServer(this);
            lanServer.start();
        }
        if (discovery == null || !discovery.isAlive()) {
            discovery = new DiscoveryResponder(this);
            discovery.start();
        }
    }

    private boolean timeUp() {
        store.rolloverIfNeeded();
        return store.getLimitMs() > 0L && store.getUsageMs() >= store.getLimitMs();
    }

    private void showTimeUp() {
        Intent up = new Intent(this, TimeUpActivity.class);
        up.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(up);
    }

    private void launchApp(String pkg) {
        if (pkg == null) return;
        if (timeUp()) {
            showTimeUp();
            return;
        }
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) {
                Log.w(TAG, "no launch intent for " + pkg);
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (!tracker.hasUsageAccess()) store.markSessionStart();
            startActivity(launch);
        } catch (Throwable t) {
            Log.w(TAG, "launch failed for " + pkg, t);
        }
    }

    private void playVideo(VideoItem item) {
        if (timeUp()) {
            showTimeUp();
            return;
        }
        if (!item.file.exists()) {
            Log.w(TAG, "video missing: " + item.file);
            tvHint.setText("视频文件已不存在，请让家长重新推送或刷新白名单");
            tvHint.setVisibility(View.VISIBLE);
            return;
        }
        Intent i = new Intent(this, VideoPlayerActivity.class);
        i.putExtra(VideoPlayerActivity.EXTRA_PATH, item.file.getAbsolutePath());
        i.putExtra(VideoPlayerActivity.EXTRA_KEY, item.key);
        startActivity(i);
    }

    private void render() {
        try {
            store.rolloverIfNeeded();

            long precise = tracker.queryTodayForegroundMs(store.getWhitelist());
            if (precise >= 0L) store.setAppUsageMs(precise);
            // 无权限时的会话结算只放在 onResume 中，避免轮询提前结算

            long usedMin = store.getUsageMs() / 60000;
            long limitMin = store.getLimitMs() / 60000;
            tvUsage.setText(getString(R.string.usage_label, (int) usedMin, (int) limitMin));

            if (!tracker.hasUsageAccess()) {
                tvHint.setText(R.string.usage_no_permission);
                tvHint.setVisibility(View.VISIBLE);
            } else {
                tvHint.setVisibility(View.GONE);
            }

            renderApps();
            renderVideos();
        } catch (Throwable t) {
            Log.w(TAG, "render failed", t);
        }
    }

    private void renderApps() {
        Set<String> white = store.getWhitelist();
        List<String> valid = new ArrayList<>();
        PackageManager pm = getPackageManager();
        for (String pkg : white) {
            try {
                pm.getApplicationInfo(pkg, 0);
                valid.add(pkg);
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        appAdapter.setPackages(valid);
        if (valid.isEmpty() && tracker.hasUsageAccess()) {
            tvHint.setText(R.string.empty_hint);
            tvHint.setVisibility(View.VISIBLE);
        }
    }

    private void renderVideos() {
        Set<String> whiteKeys = store.getVideoWhitelist();
        List<VideoItem> allowed = new ArrayList<>();
        for (VideoItem item : VideoScanner.scan(this)) {
            if (whiteKeys.contains(item.key) && item.file.exists()) allowed.add(item);
        }
        videoAdapter.setItems(allowed);
        boolean videoTab = findViewById(R.id.tab_videos).isSelected()
                || ((RadioGroup) findViewById(R.id.tabs)).getCheckedRadioButtonId() == R.id.tab_videos;
        tvEmptyVideos.setVisibility(videoTab && allowed.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!tracker.hasUsageAccess()) store.settleSession();
        IntentFilter f = new IntentFilter(ACTION_REFRESH);
        f.addAction(TimeLimitService.ACTION_CONFIG_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(refreshReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(refreshReceiver, f);
        }
        render();
        handler.post(refreshTick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshTick);
        try {
            unregisterReceiver(refreshReceiver);
        } catch (Throwable ignored) {
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(refreshTick);
        if (lanServer != null) lanServer.shutdown();
        if (discovery != null) discovery.shutdown();
        super.onDestroy();
    }
}
