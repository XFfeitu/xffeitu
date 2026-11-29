package com.kidsguard.tv;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 极简 HTTP 服务器，仅监听局域网 0.0.0.0:9090，不依赖任何第三方库。
 *
 * GET  /ping            连通性、型号、用量、权限状态
 * GET  /api/config      当前配置（含视频白名单）
 * POST /api/config      下发 {"whitelist":[],"video_whitelist":[],"daily_limit_min":60,"pin":"1234"}
 * GET  /api/apps        可启动应用列表
 * GET  /api/videos      U盘 + 已推送视频列表（含 allowed 标记）
 * POST /api/upload?name=xxx.mp4  上传视频（流式落盘，支持大文件）
 * POST /api/unlock      {"pin":"1234","minutes":15}
 *
 * 安全边界：无鉴权、明文 HTTP，仅限家庭可信局域网使用。
 */
public class LanServer extends Thread {

    public static final int PORT = 9090;
    private static final String TAG = "KGLanServer";
    private static final long MAX_UPLOAD_BYTES = 4L * 1024 * 1024 * 1024; // 4 GB

    private final Context context;
    private final ConfigStore store;
    private final UsageTracker tracker;
    private volatile boolean running = true;
    private ServerSocket serverSocket;

    public LanServer(Context context) {
        this.context = context.getApplicationContext();
        this.store = new ConfigStore(context);
        this.tracker = new UsageTracker(context);
        setName("kidsguard-lan");
    }

    @Override
    public void run() {
        try {
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(PORT));
            Log.i(TAG, "listening on " + PORT);
            while (running) {
                try {
                    Socket client = serverSocket.accept();
                    new Thread(() -> handle(client)).start();
                } catch (IOException e) {
                    if (running) Log.w(TAG, "accept failed", e);
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "cannot bind port " + PORT, e);
        }
    }

    private void handle(Socket client) {
        try (Socket s = client) {
            s.setSoTimeout(120_000);
            InputStream raw = new BufferedInputStream(s.getInputStream());

            // 手动读到请求头结束符 \r\n\r\n，避免 BufferedReader 预读吞掉二进制 body
            ByteArrayOutputStream headBuf = new ByteArrayOutputStream();
            int b;
            while ((b = raw.read()) != -1) {
                headBuf.write(b);
                int n = headBuf.size();
                if (n >= 4) {
                    byte[] a = headBuf.toByteArray();
                    if (a[n - 4] == '\r' && a[n - 3] == '\n' && a[n - 2] == '\r' && a[n - 1] == '\n') break;
                }
                if (n > 8192) {
                    writeJson(s, error("header_too_large"));
                    return;
                }
            }
            if (headBuf.size() == 0) return;

            String head = new String(headBuf.toByteArray(), StandardCharsets.US_ASCII);
            String[] headLines = head.split("\r\n");
            String[] req = headLines[0].split(" ");
            if (req.length < 2) return;
            String method = req[0].toUpperCase(Locale.US);
            String path = req[1];

            long contentLength = 0L;
            for (int i = 1; i < headLines.length; i++) {
                String h = headLines[i].toLowerCase(Locale.US);
                if (h.startsWith("content-length:")) {
                    try {
                        contentLength = Long.parseLong(h.substring(h.indexOf(':') + 1).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }

            // 视频上传：流式落盘，绝不整段读入内存
            if (path.startsWith("/api/upload") && method.equals("POST")) {
                handleUpload(s, raw, contentLength, queryParam(path, "name"));
                return;
            }

            // 普通 JSON 请求：body 限制 256 KB
            StringBuilder body = new StringBuilder();
            if (contentLength > 0 && contentLength < 262144) {
                byte[] data = new byte[(int) contentLength];
                int off = 0;
                while (off < data.length) {
                    int read = raw.read(data, off, data.length - off);
                    if (read < 0) break;
                    off += read;
                }
                body.append(new String(data, 0, off, StandardCharsets.UTF_8));
            }

            writeJson(s, route(method, path, body.toString()));
        } catch (IOException e) {
            Log.w(TAG, "handle request failed", e);
        }
    }

    private void handleUpload(Socket socket, InputStream raw, long contentLength, String rawName) {
        File target = null;
        try {
            if (contentLength <= 0 || contentLength > MAX_UPLOAD_BYTES) {
                writeJson(socket, error("invalid_size"));
                return;
            }
            String name = sanitizeName(rawName);
            if (name == null) {
                writeJson(socket, error("invalid_name"));
                return;
            }
            File dir = VideoScanner.pushedDir(context);
            target = new File(dir, name);

            try (FileOutputStream fos = new FileOutputStream(target, false)) {
                byte[] buf = new byte[64 * 1024];
                long remaining = contentLength;
                while (remaining > 0) {
                    int want = (int) Math.min(buf.length, remaining);
                    int read = raw.read(buf, 0, want);
                    if (read < 0) break;
                    fos.write(buf, 0, read);
                    remaining -= read;
                }
                fos.flush();
            }

            String key = "push|" + target.getName();
            Intent refresh = new Intent(MainActivity.ACTION_REFRESH);
            context.sendBroadcast(refresh);
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("key", key);
            out.put("name", target.getName());
            out.put("size", target.length());
            writeJson(socket, out);
        } catch (Exception e) {
            Log.w(TAG, "upload failed", e);
            if (target != null && target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            try {
                writeJson(socket, error("upload_failed"));
            } catch (IOException ignored) {
            }
        }
    }

    /** 文件名白名单化，防路径穿越与非法字符。 */
    private String sanitizeName(String rawName) {
        if (rawName == null || rawName.isEmpty()) return null;
        String decoded;
        try {
            decoded = URLDecoder.decode(rawName, "UTF-8");
        } catch (Exception e) {
            return null;
        }
        // 只取 basename，去掉任何路径成分
        int slash = Math.max(decoded.lastIndexOf('/'), decoded.lastIndexOf('\\'));
        if (slash >= 0) decoded = decoded.substring(slash + 1);
        decoded = decoded.trim();
        if (decoded.isEmpty() || ".".equals(decoded) || "..".equals(decoded)) return null;

        int dot = decoded.lastIndexOf('.');
        if (dot <= 0 || dot == decoded.length() - 1) return null;
        String ext = decoded.substring(dot + 1).toLowerCase(Locale.US);
        Set<String> allowedExt = new java.util.HashSet<>(java.util.Arrays.asList(
                "mp4", "mkv", "avi", "mov", "m4v", "ts", "rmvb", "rm", "flv", "wmv", "3gp", "webm"));
        if (!allowedExt.contains(ext)) return null;

        // 保留中文、字母、数字、点、下划线、短横线
        StringBuilder sb = new StringBuilder();
        for (char c : decoded.toCharArray()) {
            if (Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '-' || c == ' ') sb.append(c);
            else sb.append('_');
        }
        return sb.toString();
    }

    private String queryParam(String path, String key) {
        int q = path.indexOf('?');
        if (q < 0) return null;
        String query = path.substring(q + 1);
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2 && kv[0].equals(key)) return kv[1];
        }
        return null;
    }

    private void writeJson(Socket socket, JSONObject obj) throws IOException {
        byte[] payload = obj.toString().getBytes(StandardCharsets.UTF_8);
        OutputStream os = socket.getOutputStream();
        os.write(("HTTP/1.1 200 OK\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Content-Length: " + payload.length + "\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        os.write(payload);
        os.flush();
    }

    private JSONObject error(String code) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", false);
            o.put("error", code);
        } catch (JSONException ignored) {
        }
        return o;
    }

    private JSONObject route(String method, String path, String body) {
        JSONObject out = new JSONObject();
        try {
            String cleanPath = path.contains("?") ? path.substring(0, path.indexOf('?')) : path;

            if (cleanPath.equals("/ping")) {
                out.put("ok", true);
                out.put("device", android.os.Build.DEVICE);
                out.put("model", android.os.Build.MODEL);
                out.put("usage_min", store.getUsageMs() / 60000);
                out.put("limit_min", store.getLimitMs() / 60000);
                out.put("usage_access", tracker.hasUsageAccess());
                return out;
            }

            if (cleanPath.equals("/api/config")) {
                if (method.equals("POST")) {
                    store.applyConfigJson(new JSONObject(body));
                    context.sendBroadcast(new Intent(TimeLimitService.ACTION_CONFIG_CHANGED));
                    context.sendBroadcast(new Intent(MainActivity.ACTION_REFRESH));
                    out.put("ok", true);
                } else {
                    JSONObject cfg = store.configJson();
                    out.put("ok", true);
                    out.put("whitelist", cfg.getJSONArray("whitelist"));
                    out.put("video_whitelist", cfg.getJSONArray("video_whitelist"));
                    out.put("daily_limit_min", cfg.getInt("daily_limit_min"));
                    out.put("usage_min", store.getUsageMs() / 60000);
                    out.put("usage_access", tracker.hasUsageAccess());
                }
                return out;
            }

            if (cleanPath.equals("/api/apps") && method.equals("GET")) {
                Map<String, String> apps = tracker.listLaunchableApps();
                JSONArray arr = new JSONArray();
                Set<String> white = store.getWhitelist();
                List<Map.Entry<String, String>> entries = new ArrayList<>(apps.entrySet());
                entries.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.getValue(), b.getValue()));
                for (Map.Entry<String, String> e : entries) {
                    JSONObject item = new JSONObject();
                    item.put("pkg", e.getKey());
                    item.put("label", e.getValue());
                    item.put("allowed", white.contains(e.getKey()));
                    arr.put(item);
                }
                out.put("ok", true);
                out.put("apps", arr);
                return out;
            }

            if (cleanPath.equals("/api/videos") && method.equals("GET")) {
                JSONArray arr = new JSONArray();
                Set<String> white = store.getVideoWhitelist();
                for (VideoItem item : VideoScanner.scan(context)) {
                    JSONObject o = new JSONObject();
                    o.put("key", item.key);
                    o.put("name", item.name);
                    o.put("source", item.isPush() ? "push" : "usb");
                    o.put("size", item.sizeBytes);
                    o.put("allowed", white.contains(item.key));
                    arr.put(o);
                }
                out.put("ok", true);
                out.put("videos", arr);
                return out;
            }

            if (cleanPath.equals("/api/unlock") && method.equals("POST")) {
                JSONObject req = new JSONObject(body);
                String pin = req.optString("pin", "");
                if (!pin.equals(store.getPin())) {
                    out.put("ok", false);
                    out.put("error", "wrong_pin");
                    return out;
                }
                int minutes = Math.max(1, Math.min(120, req.optInt("minutes", 10)));
                Intent i = new Intent(TimeLimitService.ACTION_UNLOCK);
                i.putExtra(TimeLimitService.EXTRA_MINUTES, minutes);
                context.sendBroadcast(i);
                out.put("ok", true);
                out.put("granted_min", minutes);
                return out;
            }

            return error("not_found");
        } catch (JSONException | RuntimeException e) {
            Log.w(TAG, "route error", e);
            return error("bad_request");
        }
    }

    public void shutdown() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
    }
}
