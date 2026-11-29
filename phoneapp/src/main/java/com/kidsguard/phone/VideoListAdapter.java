package com.kidsguard.phone;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 手机端视频勾选列表。 */
public class VideoListAdapter extends BaseAdapter {

    private static class Item {
        final String key;
        final String name;
        final String source;
        final long size;
        boolean allowed;

        Item(String key, String name, String source, long size, boolean allowed) {
            this.key = key;
            this.name = name;
            this.source = source;
            this.size = size;
            this.allowed = allowed;
        }
    }

    private final Context context;
    private final List<Item> items = new ArrayList<>();

    public VideoListAdapter(Context context) {
        this.context = context;
    }

    public void load(JSONArray videos) throws JSONException {
        items.clear();
        for (int i = 0; i < videos.length(); i++) {
            JSONObject o = videos.getJSONObject(i);
            items.add(new Item(
                    o.getString("key"),
                    o.optString("name", "视频"),
                    o.optString("source", "usb"),
                    o.optLong("size", 0L),
                    o.optBoolean("allowed", false)
            ));
        }
        notifyDataSetChanged();
    }

    public JSONArray selectedKeys() throws JSONException {
        JSONArray arr = new JSONArray();
        for (Item item : items) if (item.allowed) arr.put(item.key);
        return arr;
    }

    public int selectedCount() {
        int n = 0;
        for (Item item : items) if (item.allowed) n++;
        return n;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Object getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View v = convertView;
        ViewHolder h;
        if (v == null) {
            v = LayoutInflater.from(context).inflate(R.layout.item_video, parent, false);
            h = new ViewHolder();
            h.check = v.findViewById(R.id.cb_allowed);
            h.name = v.findViewById(R.id.tv_video_name);
            h.meta = v.findViewById(R.id.tv_video_meta);
            v.setTag(h);
        } else {
            h = (ViewHolder) v.getTag();
        }
        final Item item = items.get(position);
        h.check.setChecked(item.allowed);
        h.name.setText(item.name);
        String tag = "push".equals(item.source) ? "手机推送" : "U盘";
        h.meta.setText(tag + " · " + formatSize(item.size));
        v.setOnClickListener(view -> {
            item.allowed = !item.allowed;
            notifyDataSetChanged();
        });
        return v;
    }

    private static String formatSize(long bytes) {
        if (bytes <= 0L) return "0 MB";
        if (bytes < 1024L * 1024L) return (bytes / 1024L) + " KB";
        if (bytes < 1024L * 1024L * 1024L) return (bytes / (1024L * 1024L)) + " MB";
        return String.format(java.util.Locale.getDefault(), "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    private static class ViewHolder {
        CheckBox check;
        TextView name;
        TextView meta;
    }
}
