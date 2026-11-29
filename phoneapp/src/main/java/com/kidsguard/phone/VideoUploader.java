package com.kidsguard.phone;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Log;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** 把手机选中的视频流式上传到电视端。 */
public class VideoUploader {

    private static final String TAG = "KGUploader";

    public interface Callback {
        void onProgress(int percent);
        void onDone(boolean ok, String message);
    }

    /**
     * @param uri       手机本地视频 Uri（ACTION_GET_CONTENT 返回）
     * @param ip        电视 IP
     * @param callback  进度回调（在调用线程）
     */
    public static void upload(Context context, Uri uri, String ip, Callback callback) {
        HttpURLConnection conn = null;
        ContentResolver resolver = context.getContentResolver();
        String name = queryName(resolver, uri);
        if (name == null) name = "video_" + System.currentTimeMillis() + ".mp4";

        try {
            long size = querySize(resolver, uri);
            String encoded = URLEncoder.encode(name, "UTF-8");
            URL url = new URL("http://" + ip + ":9090/api/upload?name=" + encoded);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setUseCaches(false);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(120_000);
            conn.setRequestProperty("Content-Type", "application/octet-stream");
            if (size > 0L) conn.setFixedLengthStreamingMode(size);
            else conn.setChunkedStreamingMode(64 * 1024);
            conn.connect();

            InputStream in = resolver.openInputStream(uri);
            if (in == null) throw new IllegalStateException("无法读取所选视频");
            OutputStream out = conn.getOutputStream();

            byte[] buf = new byte[64 * 1024];
            long total = 0L;
            int read;
            int lastPercent = -1;
            try {
                while ((read = in.read(buf)) > 0) {
                    out.write(buf, 0, read);
                    total += read;
                    if (size > 0L) {
                        int pct = (int) (total * 100 / size);
                        if (pct != lastPercent && pct % 5 == 0) {
                            lastPercent = pct;
                            if (callback != null) callback.onProgress(pct);
                        }
                    }
                }
            } finally {
                out.flush();
                out.close();
                in.close();
            }

            int code = conn.getResponseCode();
            String resp = readResponse(conn);
            JSONObject obj = new JSONObject(resp);
            boolean ok = code == 200 && obj.optBoolean("ok", false);
            if (callback != null) {
                callback.onDone(ok, ok
                        ? "已推送：" + obj.optString("name", name)
                        : "推送失败：" + obj.optString("error", "HTTP " + code));
            }
        } catch (Exception e) {
            Log.w(TAG, "upload failed", e);
            if (callback != null) callback.onDone(false, "推送失败：" + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String queryName(ContentResolver resolver, Uri uri) {
        String name = null;
        try (Cursor cursor = resolver.query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = cursor.getString(idx);
            }
        } catch (Exception ignored) {
        }
        if (name == null && uri.getPath() != null) {
            String p = uri.getPath();
            name = p.substring(p.lastIndexOf('/') + 1);
        }
        return name;
    }

    private static long querySize(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0) return cursor.getLong(idx);
            }
        } catch (Exception ignored) {
        }
        return -1L;
    }

    private static String readResponse(HttpURLConnection conn) {
        try {
            InputStream is = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (is == null) return "{}";
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "{}";
        }
    }
}
