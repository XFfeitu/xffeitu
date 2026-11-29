# KidsGuard — 家庭电视儿童内容管控（自用版）

一套双端 Android 源码：电视端「儿童桌面」+ 手机端「儿童电视管理」。
实现**应用白名单 + 视频白名单（U盘/手机推送）+ 每日观看时长 + 家长手机远程配置与解锁**。

---

## 1. 方案边界（先读这一节）

| 需求 | 是否覆盖 | 说明 |
|---|---|---|
| 只允许打开指定应用 | ✅ | 桌面"应用"页只显示白名单应用 |
| 只播放 U 盘 / 手机推送的指定视频 | ✅ | 桌面"视频"页只显示视频白名单内的条目 |
| 精确到第三方 App 内部的某一集 | ❌ | 由所选儿童 App 自带的片单/青少年模式负责 |
| 每日观看时长与提醒 | ✅ | 15 秒轮询；应用时长与视频时长合并计入，到点全覆盖提示并停止播放 |
| 手机远程改配置、临时解锁 | ✅ | 局域网 HTTP，PIN 校验 |
| 孩子绝对无法退出 | ❌ | 柔性方案，不启用 Kiosk/Device Owner |

**内容合规说明**：本方案的视频播放只读取家长自己放在 U 盘或从手机推送到电视私有目录的文件，不接入任何片源、不分发内容、不采集儿童个人信息，仅供家庭自用。若对外分发软件或引入在线片源，需另行评估版权与《信息网络传播视听节目许可证》等合规要求。

---

## 2. 工程结构

```
KidsGuard/
├── settings.gradle / build.gradle / gradle.properties
├── tvapp/        电视端儿童桌面
│   └── src/main/
│       ├── java/com/kidsguard/tv/
│       │   ├── MainActivity.java           桌面主页（应用/视频双 Tab）
│       │   ├── AppAdapter.java             应用网格
│       │   ├── VideoAdapter.java           视频网格
│       │   ├── VideoItem.java              视频数据模型 + 稳定 key
│       │   ├── VideoScanner.java           U盘 + 推送目录扫描
│       │   ├── VideoPlayerActivity.java    VideoView 播放器 + 时长累计
│       │   ├── ConfigStore.java            配置与每日用量持久化
│       │   ├── UsageTracker.java           UsageStats 统计 + 应用列表
│       │   ├── TimeLimitService.java       前台守护服务，15 秒轮询
│       │   ├── TimeUpActivity.java         到时全覆盖提示页
│       │   ├── LanServer.java              HTTP 服务（9090，含流式上传）
│       │   ├── DiscoveryResponder.java     UDP 发现应答（9527）
│       │   └── BootReceiver.java           开机自启
│       └── res/
└── phoneapp/     手机端
    └── src/main/
        ├── java/com/kidsguard/phone/
        │   ├── MainActivity.java           扫描/连接/勾选/推送/下发/解锁
        │   ├── AppListAdapter.java         应用勾选列表
        │   ├── VideoListAdapter.java       视频勾选列表
        │   ├── VideoUploader.java          本地视频流式上传
        │   ├── Discovery.java              UDP 广播发现电视
        │   ├── ApiClient.java              HTTP 客户端
        │   └── TvDevice.java               设备模型
        └── res/
```

**关键通信协议**（局域网明文 HTTP，端口 9090）：

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | `/ping` | 连通性、型号、用量、权限状态 |
| GET | `/api/config` | 读取应用白名单、视频白名单、时长上限 |
| POST | `/api/config` | 下发 `{whitelist, video_whitelist, daily_limit_min, pin}` |
| GET | `/api/apps` | 电视上所有可启动应用 |
| GET | `/api/videos` | U 盘 + 已推送视频清单（含 `allowed` 标记） |
| POST | `/api/upload?name=xxx.mp4` | 手机推送视频，流式落盘（上限 4 GB） |
| POST | `/api/unlock` | `{pin, minutes}` 临时追加时长 |

UDP 发现：手机向 `255.255.255.255:9527` 广播 `KG_DISCOVER`，电视回 `KG_TV|型号|Android版本`。

---

## 3. 视频功能设计要点

### 3.1 视频来源与稳定 key
- **手机推送**：上传到电视端私有目录 `files/pushed_videos/`，key 为 `push|文件名`。
- **U 盘**：扫描 `/storage`、`/mnt/media_rw`、`/mnt/usb`、`/mnt/external_sd`、`/udisk` 下的可移动卷，浅层递归（限深 4），key 为 `usb|卷名/相对路径`。
  - 用"卷名 + 相对路径"而非绝对路径，U 盘盘符变化后白名单仍匹配。
  - 支持扩展名：mp4/mkv/avi/mov/m4v/ts/rmvb/rm/flv/wmv/3gp/webm。
- 电视端只显示视频白名单内且文件仍存在的条目；手机端勾选后下发。

### 3.2 时长统计不重复
| 场景 | 统计路径 |
|---|---|
| 白名单儿童 App 前台 | `UsageStatsManager`（精确）或会话兜底（无权限时） |
| 本方案播放器播放视频 | `VideoPlayerActivity` 前台期间累计到独立的 `video_usage_ms` |
| 当日总时长 | 两者之和；视频播放时前台是电视端自身，不在儿童 App 白名单内，不会重复计时 |

视频播放期间按遥控器暂停键仍计入观看时长（符合"看电视时长"管控目的）；切到后台或到点时结算并停止，到点广播会强制关闭播放器。

### 3.3 大文件传输
上传采用流式读写：电视端逐块把 socket 数据写入文件（64 KB 缓冲），不整段载入内存；单文件上限 4 GB。文件名白名单化处理，防路径穿越与非法扩展名。

---

## 4. 构建 APK

本机环境无 Java / Gradle / Android SDK，源码已写好但**未编译**。有两种构建方式：

### 方式 A：云端自动编译（推荐，无需安装任何开发环境）

工程已内置 `.github/workflows/build-apk.yml`。把整个 `KidsGuard` 目录上传到 GitHub 仓库，Actions 会自动编译并产出 `KidsGuard-TV.apk` 与 `KidsGuard-Phone.apk` 供下载。**完整逐步操作（含隐藏文件夹注意事项、下载与安装）见 [`CLOUD_BUILD.md`](CLOUD_BUILD.md)。**

### 方式 B：本地 Android Studio

1. Android Studio → Open → 选择 `KidsGuard` 目录。
2. 首次打开会自动下载 Gradle 8.x 与 AGP 8.1.4（见根 `build.gradle`）。
3. JDK 选择 17（AGP 8.1.4 要求）。
4. 构建：
   - `./gradlew :tvapp:assembleDebug`
   - `./gradlew :phoneapp:assembleDebug`
5. 产物：
   - `tvapp/build/outputs/apk/debug/tvapp-debug.apk`
   - `phoneapp/build/outputs/apk/debug/phoneapp-debug.apk`

> `compileSdk 34 / targetSdk 33 / minSdk 24`，AGP 8.1.4 + Gradle 8.4 + JDK 17，无第三方库依赖（org.json 为 Android 内置）。

---

## 5. 安装到小米电视

**5.1 打开开发者模式**
- 设置 → 关于 → 连续点击「产品型号」7 次。
- 设置 → 账号与安全 → 打开「ADB 调试」和「安装未知来源的应用」。

**5.2 连接并安装**
```bash
adb connect <电视IP>:5555
adb install -r tvapp-debug.apk

# 时长统计权限（关键，否则退化为会话兜底计时）
adb shell pm grant com.kidsguard.tv android.permission.PACKAGE_USAGE_STATS

# 存储权限（Android 6–9；新版本用运行时授权）
adb shell pm grant com.kidsguard.tv android.permission.READ_EXTERNAL_STORAGE
adb shell pm grant com.kidsguard.tv android.permission.WRITE_EXTERNAL_STORAGE

# 后台启动（部分 MIUI TV 版本需要）
adb shell appops set com.kidsguard.tv RUN_BACKGROUND allow
adb shell appops set com.kidsguard.tv START_FOREGROUND allow
```

**5.3 设为默认桌面**
- 按 HOME → 桌面选择框 → 选「儿童桌面」→ 勾选「始终」。
- 若不弹出选择框（小米 `isThirdpartyHomeAllowed` 白名单限制）：
```bash
adb shell cmd package set-home-activity com.kidsguard.tv/com.kidsguard.tv.MainActivity
```

> 小米国行固件对第三方桌面有对抗（HOME 键锁定、待机强杀第三方进程）。若默认桌面被恢复，本方案退化为"手动进入儿童桌面"，柔性管控仍可用，但孩子可按 HOME 回原桌面。**这是柔性方案的固有限制。**

**5.4 手机端**
```bash
adb install -r phoneapp-debug.apk
```
手机与电视连同一 Wi-Fi。

---

## 6. 使用流程

**首次配置**
1. 手机打开管理端 → 扫描电视（或手动输入 IP）→ 连接。
2. 在"允许的应用"里勾选 2–3 个内容已分级的儿童 App。
3. 插入 U 盘后点"刷新清单"，或点"推送视频"从手机上传；在"允许播放的视频"里勾选。
4. 设每日时长（如 60 分钟）、家长 PIN（默认 1234）。
5. 点"下发到电视"。

**日常**
- 孩子按 HOME 进入儿童桌面 → "应用"页只有白名单 App，"视频"页只有白名单视频。
- 视频用电视遥控器可播放/暂停/快进。
- 到时：15 秒内弹出全覆盖提示，正在播放的视频被强制停止。
- 临时放宽：手机端输入 PIN → 追加 15 分钟 → 电视提示页自动关闭。

---

## 7. 已知限制与风险

1. **非绝对锁定**：孩子若知道如何回系统桌面可绕过白名单。绝对锁定需 Device Owner + Kiosk，与柔性定位不符。
2. **U 盘扫描受系统限制**：Android 11+ 分区存储下直接遍历 `/storage` 可能被限制；部分 TV 固件可行，部分不可行。若扫描不到 U 盘视频，请改用"推送视频"方式。
3. **视频解码能力**：VideoView 依赖系统解码器，MKV/RMVB/某些 H.265 编码可能无法播放（会提示"无法解码"）。建议推送 MP4（H.264 + AAC）格式。
4. **时长统计权限**：`PACKAGE_USAGE_STATS` 未授予时退化为会话兜底；手机端会显示 ⚠ 提示。
5. **局域网明文通信**：HTTP 无鉴权、无 TLS，仅限家庭可信 Wi-Fi；访客网络隔离时扫描不到电视。
6. **开机自启**：`BOOT_COMPLETED` 在部分国产固件被限制，重启后打开一次儿童桌面即可重新拉起服务。
7. **大文件上传**：依赖 Wi-Fi 稳定性；中断会删除半成品文件，需重新推送。
8. **合规**：仅供家庭自用，不分发内容、不采集儿童个人信息。

---

## 8. 自查记录（交付前）

- ✅ 20 个 Java 文件、13 个 XML 文件，目录结构完整。
- ✅ 广播接收器在 Android 13 下均声明 `RECEIVER_NOT_EXPORTED`。
- ✅ 应用列表同时查 `LAUNCHER` 与 `LEANBACK_LAUNCHER`；视频列表按来源+名称排序。
- ✅ 时长分路累计（应用/视频），避免 UsageStats 覆盖视频时长；到点强制停止播放器。
- ✅ 视频上传流式落盘、文件名白名单化、4 GB 上限；视频 key 用相对路径抵抗盘符变化。
- ✅ 全部字符串/ID 资源引用与定义交叉核对一致；两端协议端点与字段一致。
- ✅ 补充 `proguard-rules.pro` × 2（build.gradle 引用但此前缺失，会导致打包报文件不存在）。
- ✅ 源码零 `androidx.*` 引用，与"仅平台 API + Java 标准库 + org.json"的依赖声明一致。
- ✅ 新增云端编译：`.github/workflows/build-apk.yml`（AGP 8.1.4 / Gradle 8.4 / JDK 17 / compileSdk 34），`CLOUD_BUILD.md` 为上传与安装指南。
- ⚠️ **仍未编译**：本机无 JDK / Gradle / Android SDK。已配置 GitHub Actions 云端编译，实际构建结果以 Actions 页面为准；若失败请提供日志。
