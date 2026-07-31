package com.rauaap.applauncher;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Results list. The list is drawn bottom-up — position 0 is the <em>worst</em>
 * match, so the best one sits closest to the input and to your thumb.
 */
final class ResultAdapter extends BaseAdapter {

    private final LayoutInflater inflater;
    private final IconLoader iconLoader;
    private final List<AppEntry> entries = new ArrayList<>();

    ResultAdapter(Context context, IconLoader iconLoader) {
        this.inflater = LayoutInflater.from(context);
        this.iconLoader = iconLoader;
    }

    /** @param ranked best match first; stored reversed for bottom-up display */
    void setResults(List<AppEntry> ranked) {
        entries.clear();
        for (int i = ranked.size() - 1; i >= 0; i--) {
            entries.add(ranked.get(i));
        }
        notifyDataSetChanged();
    }

    /** The best match, or null when there are no results. */
    AppEntry topResult() {
        return entries.isEmpty() ? null : entries.get(entries.size() - 1);
    }

    @Override
    public int getCount() {
        return entries.size();
    }

    @Override
    public AppEntry getItem(int position) {
        return entries.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView != null
                ? convertView
                : inflater.inflate(R.layout.item_result, parent, false);

        AppEntry entry = entries.get(position);
        ((TextView) view.findViewById(R.id.result_label)).setText(entry.label);
        iconLoader.load(entry, view.findViewById(R.id.result_icon));
        return view;
    }
}
