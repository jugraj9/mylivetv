package com.mylivetv.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Rows of the guide: channel cell on the left, programme blocks on the right. */
final class ChannelAdapter extends BaseAdapter {
    private final LayoutInflater inflater;
    private final int logoPx;
    List<Channel> items = new ArrayList<>();
    int active = -1;

    ChannelAdapter(LayoutInflater inflater, int logoPx) {
        this.inflater = inflater;
        this.logoPx = logoPx;
    }

    @Override public int getCount() { return items.size(); }
    @Override public Channel getItem(int i) { return items.get(i); }
    @Override public long getItemId(int i) { return i; }
    @Override public boolean hasStableIds() { return false; }

    private static final class Holder {
        View cell;
        TextView num;
        ImageView logo;
        TextView name;
        ProgramsView progs;
    }

    @Override public View getView(int pos, View v, ViewGroup parent) {
        Holder h;
        if (v == null) {
            v = inflater.inflate(R.layout.row_channel, parent, false);
            h = new Holder();
            h.cell = v.findViewById(R.id.cell);
            h.num = v.findViewById(R.id.num);
            h.logo = v.findViewById(R.id.logo);
            h.name = v.findViewById(R.id.name);
            h.progs = v.findViewById(R.id.progs);
            v.setTag(h);
        } else {
            h = (Holder) v.getTag();
        }
        Channel ch = items.get(pos);
        boolean on = pos == active;
        h.cell.setBackground(Rounded.of(v.getContext(), on ? 0xFF2C2F36 : 0xFF17191D));
        h.num.setText(String.valueOf(ch.number));
        h.name.setText(ch.name);
        h.name.setTextColor(on ? 0xFFFFFFFF : 0xFFD8DADD);
        Images.load(h.logo, ch.logo, logoPx);
        h.progs.bind(ch, on);
        return v;
    }
}
