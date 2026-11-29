package com.kidsguard.tv;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.MediaController;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;

/**
 * 自建视频播放器。播放时长独立累计到 ConfigStore.addVideoUsageMs，
 * 与儿童 App 的 UsageStats 统计互不干扰。
 * 计时口径：播放器处于前台期间计入观看时长（用户按暂停键也计入，
 * 符合"看电视时长"的管控目的）；切到后台/到点时结算并停止。
 */
public class VideoPlayerActivity extends Activity {

    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_KEY = "key";
    private static final String TAG = "KGVideoPlayer";

    private ConfigStore store;
    private VideoView videoView;
    private long playStartMs = 0L;   // 当前连续播放段起点，0 表示未在计时
    private boolean paused = false;  // 是否处于暂停结算待恢复状态
    private boolean receiverRegistered = false;

    private final BroadcastReceiver timeUpReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            settle();
            if (videoView != null && videoView.isPlaying()) videoView.pause();
            Toast.makeText(VideoPlayerActivity.this, "观看时间已用完", Toast.LENGTH_LONG).show();
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new ConfigStore(this);

        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null) {
            Toast.makeText(this, "视频路径无效", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        File file = new File(path);
        if (!file.exists() || !file.canRead()) {
            Toast.makeText(this, "视频文件不存在或不可读", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        store.rolloverIfNeeded();
        if (store.getLimitMs() > 0L && store.getUsageMs() >= store.getLimitMs()) {
            startActivity(new Intent(this, TimeUpActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
            finish();
            return;
        }

        videoView = new VideoView(this);
        setContentView(videoView);
        MediaController controller = new MediaController(this);
        controller.setAnchorView(videoView);
        videoView.setMediaController(controller);
        videoView.setVideoURI(Uri.fromFile(file));

        videoView.setOnPreparedListener(mp -> startTiming());
        videoView.setOnErrorListener((mp, what, extra) -> {
            Log.w(TAG, "play error what=" + what + " extra=" + extra);
            Toast.makeText(this, "无法解码该视频格式", Toast.LENGTH_LONG).show();
            settle();
            return true;
        });
        videoView.setOnCompletionListener(mp -> {
            settle();
            finish();
        });
        videoView.requestFocus();
    }

    private void startTiming() {
        if (playStartMs == 0L && !paused) {
            playStartMs = System.currentTimeMillis();
        }
    }

    /** 结算当前播放段；stopPlayback/结束后不再恢复。 */
    private void settle() {
        if (playStartMs <= 0L) return;
        long delta = Math.max(0L, System.currentTimeMillis() - playStartMs);
        store.addVideoUsageMs(delta);
        playStartMs = 0L;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter(TimeLimitService.ACTION_TIME_UP);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(timeUpReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(timeUpReceiver, f);
            }
            receiverRegistered = true;
        }
        if (paused) {
            paused = false;
            startTiming();
            if (videoView != null && !videoView.isPlaying()) {
                try {
                    videoView.start();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @Override
    protected void onPause() {
        settle();
        paused = true;
        if (videoView != null && videoView.isPlaying()) videoView.pause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        settle();
        if (receiverRegistered) {
            try {
                unregisterReceiver(timeUpReceiver);
            } catch (Throwable ignored) {
            }
            receiverRegistered = false;
        }
        if (videoView != null) videoView.stopPlayback();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        settle();
        super.onBackPressed();
    }
}
