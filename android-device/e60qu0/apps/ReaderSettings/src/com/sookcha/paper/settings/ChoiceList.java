package com.sookcha.paper.settings;

import android.content.Context;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.List;

/** A plain single-choice list: title, optional summary, bold + check for the current item. */
final class ChoiceList {
    interface Listener {
        void onChoose(int position);
    }

    static ListView create(final Context c, final List<String[]> rows, final int checked,
            final Listener listener) {
        ListView list = new ListView(c);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int p) { return rows.get(p); }
            @Override public long getItemId(int p) { return p; }

            @Override
            public View getView(int p, View convert, ViewGroup parent) {
                LinearLayout row = convert != null ? (LinearLayout) convert : newRow(c);
                TextView title = (TextView) row.getChildAt(0);
                TextView summary = (TextView) row.getChildAt(1);
                String[] r = rows.get(p);
                boolean on = p == checked;
                title.setText(on ? "✓  " + r[0] : r[0]);
                title.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                summary.setText(r.length > 1 ? r[1] : "");
                summary.setVisibility(r.length > 1 ? View.VISIBLE : View.GONE);
                return row;
            }
        });
        list.setOnItemClickListener((parent, view, position, id) -> listener.onChoose(position));
        if (checked > 3) list.setSelection(checked - 3);
        return list;
    }

    private static LinearLayout newRow(Context c) {
        float d = c.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding((int) (16 * d), (int) (12 * d), (int) (16 * d), (int) (12 * d));
        TextView title = new TextView(c);
        title.setTextColor(Color.BLACK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        TextView summary = new TextView(c);
        summary.setTextColor(0xFF444444);
        summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        row.addView(title);
        row.addView(summary);
        return row;
    }

    private ChoiceList() {}
}
