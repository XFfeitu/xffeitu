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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 应用勾选列表。 */
public class AppListAdapter extends BaseAdapter {

    private static class Item {
        final String pkg;
        final String label;
        boolean allowed;

        Item(String pkg, String label, boolean allowed) {
            this.pkg = pkg;
            this.label = label;
            this.allowed = allowed;
        }
    }

    private final Context context;
    private final List<Item> items = new ArrayList<>();

    public AppListAdapter(Context context) {
        this.context = context;
    }

    public void load(JSONArray apps, Set<String> whitelist) throws JSONException {
        items.clear();
        for (int i = 0; i < apps.length(); i++) {
            JSONObject o = apps.getJSONObject(i);
            String pkg = o.getString("pkg");
            String label = o.optString("label", pkg);
            boolean allowed = o.optBoolean("allowed", false) || whitelist.contains(pkg);
            items.add(new Item(pkg, label, allowed));
        }
        notifyDataSetChanged();
    }

    public JSONArray selectedPackages() throws JSONException {
        JSONArray arr = new JSONArray();
        for (Item item : items) {
            if (item.allowed) arr.put(item.pkg);
        }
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
            v = LayoutInflater.from(context).inflate(R.layout.item_app, parent, false);
            h = new ViewHolder();
            h.check = v.findViewById(R.id.cb_allowed);
            h.label = v.findViewById(R.id.tv_label);
            h.pkg = v.findViewById(R.id.tv_pkg);
            v.setTag(h);
        } else {
            h = (ViewHolder) v.getTag();
        }

        final Item item = items.get(position);
        h.check.setChecked(item.allowed);
        h.label.setText(item.label);
        h.pkg.setText(item.pkg);

        // 整行点击切换勾选（CheckBox 本身禁用点击，避免事件冲突）
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                item.allowed = !item.allowed;
                notifyDataSetChanged();
            }
        });
        return v;
    }

    private static class ViewHolder {
        CheckBox check;
        TextView label;
        TextView pkg;
    }
}
