package com.kidsguard.tv;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 扫描两类视频：
 *  1) 手机推送：应用私有目录 files/pushed_videos/
 *  2) U 盘：常见挂载路径 + StorageManager 枚举的可移动卷
 *
 * 只做一层或浅层递归（限深 4），避免全盘扫描卡顿。
 */
public class VideoScanner {

    private static final Set<String> VIDEO_EXT = new HashSet<>(Arrays.asList(
            "mp4", "mkv", "avi", "mov", "m4v", "ts", "rmvb", "rm", "flv", "wmv", "3gp", "webm"));

    private static final String[] USB_ROOTS = {
            "/storage", "/mnt/media_rw", "/mnt/usb", "/mnt/external_sd", "/udisk"
    };

    /** 手机推送视频的存放目录（电视端私有，外部 App 不可见）。 */
    public static File pushedDir(Context context) {
        File dir = new File(context.getFilesDir(), "pushed_videos");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static List<VideoItem> scan(Context context) {
        List<VideoItem> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        // 1) 手机推送
        File pushDir = pushedDir(context);
        List<File> pushFiles = new ArrayList<>();
        walk(pushDir, pushFiles, 0);
        for (File f : pushFiles) {
            VideoItem item = new VideoItem(
                    "push|" + f.getName(), f, f.getName(), VideoItem.Source.PUSH);
            if (seen.add(item.key)) result.add(item);
        }

        // 2) U 盘
        for (String rootPath : USB_ROOTS) {
            File root = new File(rootPath);
            if (!root.exists() || !root.isDirectory()) continue;
            File[] volumes = root.listFiles();
            if (volumes == null) continue;
            for (File vol : volumes) {
                if (!vol.isDirectory()) continue;
                String volName = vol.getName();
                // 跳过内部存储与系统伪目录
                if ("emulated".equals(volName) || "self".equals(volName)
                        || "sdcard0".equals(volName) || volName.startsWith(".")) continue;
                List<File> files = new ArrayList<>();
                walk(vol, files, 0);
                for (File f : files) {
                    String rel = relativePath(vol, f);
                    String key = "usb|" + volName + "/" + rel;
                    VideoItem item = new VideoItem(key, f, f.getName(), VideoItem.Source.USB);
                    if (seen.add(item.key)) result.add(item);
                }
            }
        }

        Collections.sort(result, (a, b) -> {
            if (a.source != b.source) return a.source.compareTo(b.source);
            return String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name);
        });
        return result;
    }

    private static void walk(File dir, List<File> out, int depth) {
        if (depth > 4 || dir == null || !dir.isDirectory()) return;
        File[] children;
        try {
            children = dir.listFiles();
        } catch (Exception ignored) {
            return;
        }
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) {
                if (!f.getName().startsWith(".")) walk(f, out, depth + 1);
            } else if (f.isFile() && isVideo(f.getName())) {
                out.add(f);
            }
        }
    }

    private static boolean isVideo(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return false;
        String ext = name.substring(dot + 1).toLowerCase(Locale.US);
        return VIDEO_EXT.contains(ext);
    }

    private static String relativePath(File root, File file) {
        String r = root.getAbsolutePath();
        String f = file.getAbsolutePath();
        if (f.startsWith(r)) {
            String rel = f.substring(r.length());
            while (rel.startsWith("/")) rel = rel.substring(1);
            return rel;
        }
        return file.getName();
    }
}
