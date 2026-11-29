package com.kidsguard.tv;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 电视端视频网格（仅展示白名单内的视频）。 */
public class VideoAdapter extends BaseAdapter {

    private final Context context;
    private final List<VideoItem> items = new ArrayList<>();

    public VideoAdapter(Context context) {
        this.context = context;
    }

    public void setItems(List<VideoItem> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public VideoItem getItem(int position) {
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
            v = LayoutInflater.from(context).inflate(R.layout.item_app, parent, false);
            h = new ViewHolder();
            h.icon = v.findViewById(R.id.iv_icon);
            h.label = v.findViewById(R.id.tv_label);
            v.setTag(h);
        } else {
            h = (ViewHolder) v.getTag();
        }
        VideoItem item = items.get(position);
        h.icon.setImageResource(item.isPush()
                ? android.R.drawable.ic_menu_upload
                : android.R.drawable.ic_dialog_dialer);
        h.label.setText(item.name);
        return v;
    }

    private static class ViewHolder {
        ImageView icon;
        TextView label;
    }
}
