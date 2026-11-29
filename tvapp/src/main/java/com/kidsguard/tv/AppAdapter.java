package com.kidsguard.tv;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 桌面上的应用网格。 */
public class AppAdapter extends BaseAdapter {

    private final Context context;
    private final PackageManager pm;
    private final List<String> packages = new ArrayList<>();

    public AppAdapter(Context context) {
        this.context = context;
        this.pm = context.getPackageManager();
    }

    public void setPackages(List<String> pkgs) {
        packages.clear();
        if (pkgs != null) packages.addAll(pkgs);
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return packages.size();
    }

    @Override
    public Object getItem(int position) {
        return packages.get(position);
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

        String pkg = packages.get(position);
        try {
            android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            Drawable icon = pm.getApplicationIcon(ai);
            h.icon.setImageDrawable(icon);
            h.label.setText(pm.getApplicationLabel(ai));
        } catch (PackageManager.NameNotFoundException e) {
            h.icon.setImageResource(android.R.drawable.ic_delete);
            h.label.setText(pkg);
        }
        return v;
    }

    private static class ViewHolder {
        ImageView icon;
        TextView label;
    }
}
