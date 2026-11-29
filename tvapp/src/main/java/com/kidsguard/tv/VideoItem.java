package com.kidsguard.tv;

import java.io.File;

/**
 * 一条可播放视频。
 *
 * key 是白名单使用的稳定标识，格式为：
 *   push|<文件名>           手机推送到私有目录的视频
 *   usb|<U盘根名>/<相对路径>  U 盘视频（不含具体挂载点，盘符变化后仍匹配）
 */
public class VideoItem {

    public enum Source { PUSH, USB }

    public final String key;
    public final File file;
    public final String name;
    public final Source source;
    public final long sizeBytes;

    public VideoItem(String key, File file, String name, Source source) {
        this.key = key;
        this.file = file;
        this.name = name;
        this.source = source;
        this.sizeBytes = file.length();
    }

    public boolean isPush() {
        return source == Source.PUSH;
    }

    @Override
    public String toString() {
        return name;
    }
}
