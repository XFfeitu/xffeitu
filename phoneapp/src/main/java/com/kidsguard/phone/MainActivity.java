package com.kidsguard.phone;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 手机端主界面：发现电视 → 读取应用/视频 → 勾选白名单 → 下发 → 推送视频 → 解锁。 */
public class MainActivity extends Activity {

    private static final int REQ_PICK_VIDEO = 1001;

    private TextView tvStatus;
    private EditText etIp;
    private EditText etLimit;
    private EditText etPin;
    private EditText etUnlockMin;
    private ListView listApps;
    private ListView listVideos;
    private TextView tvVideoEmpty;
    private ProgressBar progressPush;
    private Button btnPush;
    private AppListAdapter appAdapter;
    private VideoListAdapter videoAdapter;

    private String tvIp;
    private Handler main;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        main = new Handler(Looper.getMainLooper());

        tvStatus = findViewById(R.id.tv_status);
        etIp = findViewById(R.id.et_ip);
        etLimit = findViewById(R.id.et_limit);
        etPin = findViewById(R.id.et_pin);
        etUnlockMin = findViewById(R.id.et_unlock_min);
        listApps = findViewById(R.id.list_apps);
        listVideos = findViewById(R.id.list_videos);
        tvVideoEmpty = findViewById(R.id.tv_video_empty);
        progressPush = findViewById(R.id.progress_push);
        btnPush = findViewById(R.id.btn_push_video);

        appAdapter = new AppListAdapter(this);
        videoAdapter = new VideoListAdapter(this);
        listApps.setAdapter(appAdapter);
        listVideos.setAdapter(videoAdapter);

        findViewById(R.id.btn_scan).setOnClickListener(v -> scan());
        findViewById(R.id.btn_connect).setOnClickListener(v -> {
            String ip = etIp.getText().toString().trim();
            if (ip.isEmpty()) {
                toast("请输入电视 IP 或先扫描");
                return;
            }
            connect(ip);
        });
        findViewById(R.id.btn_apply).setOnClickListener(v -> applyConfig());
        findViewById(R.id.btn_unlock).setOnClickListener(v -> unlock());

        findViewById(R.id.btn_refresh_videos).setOnClickListener(v -> {
            if (tvIp == null || tvIp.isEmpty()) {
                toast("请先连接电视");
                return;
            }
            loadVideos(tvIp);
            toast("已重新扫描电视上的视频");
        });

        btnPush.setOnClickListener(v -> {
            if (tvIp == null || tvIp.isEmpty()) {
                toast("请先连接电视");
                return;
            }
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("video/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            try {
                startActivityForResult(Intent.createChooser(pick, "选择要推送的视频"), REQ_PICK_VIDEO);
            } catch (Exception e) {
                toast("无法打开文件选择器");
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_VIDEO || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        String ip = tvIp;
        btnPush.setEnabled(false);
        progressPush.setVisibility(View.VISIBLE);
        progressPush.setProgress(0);
        tvStatus.setText("正在推送视频…");

        new Thread(() -> VideoUploader.upload(this, uri, ip, new VideoUploader.Callback() {
            @Override
            public void onProgress(int percent) {
                main.post(() -> {
                    progressPush.setProgress(percent);
                    tvStatus.setText("正在推送视频 " + percent + "%");
                });
            }

            @Override
            public void onDone(boolean ok, String message) {
                main.post(() -> {
                    btnPush.setEnabled(true);
                    progressPush.setVisibility(View.GONE);
                    tvStatus.setText(message);
                    toast(message);
                    if (ok) loadVideos(ip); // 上传成功后刷新视频清单
                });
            }
        })).start();
    }

    private void scan() {
        tvStatus.setText(getString(R.string.scanning));
        new Thread(() -> {
            List<TvDevice> devices = Discovery.discover(3500);
            main.post(() -> {
                if (devices.isEmpty()) {
                    tvStatus.setText(R.string.no_device);
                    return;
                }
                tvStatus.setText(getString(R.string.device_found, devices.size()));
                TvDevice first = devices.get(0);
                etIp.setText(first.ip());
                connect(first.ip());
            });
        }).start();
    }

    private void connect(String ip) {
        this.tvIp = ip;
        tvStatus.setText("正在连接 " + ip + " …");
        new Thread(() -> {
            try {
                ApiClient api = new ApiClient(ip);
                JSONObject ping = api.get("/ping");
                if (!ping.optBoolean("ok", false)) throw new Exception("电视端未响应");

                JSONObject cfg = api.get("/api/config");
                JSONArray apps = api.get("/api/apps").getJSONArray("apps");
                Set<String> white = new HashSet<>();
                JSONArray w = cfg.optJSONArray("whitelist");
                if (w != null) {
                    for (int i = 0; i < w.length(); i++) white.add(w.getString(i));
                }
                int limit = cfg.optInt("daily_limit_min", 60);
                boolean usageAccess = cfg.optBoolean("usage_access", false);

                JSONArray finalApps = apps;
                Set<String> finalWhite = white;
                int finalLimit = limit;
                boolean finalAccess = usageAccess;
                main.post(() -> {
                    try {
                        appAdapter.load(finalApps, finalWhite);
                        etLimit.setText(String.valueOf(finalLimit));
                        String model = ping.optString("model", "电视");
                        tvStatus.setText(getString(R.string.connected, model)
                                + (finalAccess ? "" : "  ⚠ 时长统计权限未授予"));
                        if (!finalAccess) toast("电视端缺少 UsageStats 权限，请用 ADB 授权");
                    } catch (Exception e) {
                        tvStatus.setText("解析失败：" + e.getMessage());
                    }
                });
                loadVideos(ip);
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                main.post(() -> tvStatus.setText(getString(R.string.connect_failed, msg)));
            }
        }).start();
    }

    /** 拉取电视端视频清单（U盘 + 已推送）。 */
    private void loadVideos(String ip) {
        new Thread(() -> {
            try {
                JSONArray videos = new ApiClient(ip).get("/api/videos").getJSONArray("videos");
                main.post(() -> {
                    try {
                        videoAdapter.load(videos);
                        tvVideoEmpty.setVisibility(videos.length() == 0 ? View.VISIBLE : View.GONE);
                    } catch (Exception e) {
                        tvStatus.setText("视频清单解析失败：" + e.getMessage());
                    }
                });
            } catch (Exception e) {
                main.post(() -> tvStatus.setText("读取视频清单失败：" + e.getMessage()));
            }
        }).start();
    }

    private void applyConfig() {
        if (tvIp == null || tvIp.isEmpty()) {
            toast("请先连接电视");
            return;
        }
        try {
            int limit = Integer.parseInt(etLimit.getText().toString().trim());
            if (limit < 1 || limit > 1440) {
                toast("时长请填 1–1440 分钟");
                return;
            }
            String pin = etPin.getText().toString().trim();
            if (pin.isEmpty()) pin = "1234";

            JSONObject body = new JSONObject();
            body.put("whitelist", appAdapter.selectedPackages());
            body.put("video_whitelist", videoAdapter.selectedKeys());
            body.put("daily_limit_min", limit);
            body.put("pin", pin);

            String ip = tvIp;
            tvStatus.setText("正在下发…");
            new Thread(() -> {
                try {
                    JSONObject r = new ApiClient(ip).post("/api/config", body);
                    boolean ok = r.optBoolean("ok", false);
                    int apps = appAdapter.selectedCount();
                    int videos = videoAdapter.selectedCount();
                    main.post(() -> {
                        if (ok) {
                            tvStatus.setText("已下发：" + apps + " 个应用、" + videos + " 个视频，每日 " + limit + " 分钟");
                            toast("配置已生效");
                        } else {
                            tvStatus.setText("下发失败：" + r.toString());
                        }
                    });
                } catch (Exception e) {
                    main.post(() -> tvStatus.setText("下发失败：" + e.getMessage()));
                }
            }).start();
        } catch (Exception e) {
            toast("配置有误：" + e.getMessage());
        }
    }

    private void unlock() {
        if (tvIp == null || tvIp.isEmpty()) {
            toast("请先连接电视");
            return;
        }
        try {
            int minutes = Integer.parseInt(etUnlockMin.getText().toString().trim());
            if (minutes < 1 || minutes > 120) {
                toast("解锁时长请填 1–120 分钟");
                return;
            }
            JSONObject body = new JSONObject();
            body.put("pin", etPin.getText().toString().trim());
            body.put("minutes", minutes);
            String ip = tvIp;

            new Thread(() -> {
                try {
                    JSONObject r = new ApiClient(ip).post("/api/unlock", body);
                    boolean ok = r.optBoolean("ok", false);
                    main.post(() -> {
                        if (ok) toast("已追加 " + minutes + " 分钟");
                        else toast("解锁失败：PIN 错误或电视未响应");
                    });
                } catch (Exception e) {
                    main.post(() -> toast("解锁失败：" + e.getMessage()));
                }
            }).start();
        } catch (Exception e) {
            toast("请输入有效分钟数");
        }
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
