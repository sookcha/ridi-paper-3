package com.sookcha.paper.settings;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Small floating panel: light on/off, brightness and warmth. */
public class FrontlightActivity extends Activity {
    private static final int STEP = 5;

    private Switch mSwitch;
    private SeekBar mBrightness;
    private TextView mValue;
    private boolean mUpdating;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(40), dp(32), dp(40), dp(32));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(getString(R.string.frontlight), 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mSwitch = new Switch(this);
        mSwitch.setOnCheckedChangeListener((b, on) -> {
            if (mUpdating) return;
            Frontlight.setOn(this, on);
            refresh();
        });
        top.addView(mSwitch);
        root.addView(top);

        root.addView(label(getString(R.string.brightness)));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView minus = button("−");
        minus.setOnClickListener(v -> step(-STEP));
        row.addView(minus, new LinearLayout.LayoutParams(dp(56), dp(56)));
        mBrightness = new SeekBar(this);
        mBrightness.setMax(100);
        mBrightness.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) setPercent(p);
            }
        });
        row.addView(mBrightness, new LinearLayout.LayoutParams(0, dp(56), 1f));
        TextView plus = button("+");
        plus.setOnClickListener(v -> step(STEP));
        row.addView(plus, new LinearLayout.LayoutParams(dp(56), dp(56)));
        mValue = text("", 16);
        mValue.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.addView(mValue, new LinearLayout.LayoutParams(dp(64), dp(56)));
        root.addView(row);

        if (Frontlight.hasWarmth()) {
            root.addView(label(getString(R.string.warmth)));
            LinearLayout warm = new LinearLayout(this);
            warm.setGravity(Gravity.CENTER_VERTICAL);
            warm.addView(text(getString(R.string.cooler), 15));
            SeekBar warmth = new SeekBar(this);
            warmth.setMax(Frontlight.maxWarmth());
            warmth.setProgress(Frontlight.warmth());
            warmth.setOnSeekBarChangeListener(new SimpleSeek() {
                @Override
                public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    if (fromUser) Frontlight.setWarmth(p);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1f);
            lp.leftMargin = lp.rightMargin = dp(8);
            warm.addView(warmth, lp);
            warm.addView(text(getString(R.string.warmer), 15));
            root.addView(warm);
        }

        setContentView(root);
        getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        getWindow().setGravity(Gravity.BOTTOM);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void step(int delta) {
        setPercent(Math.max(0, Math.min(100, Frontlight.percent(this) + delta)));
    }

    private void setPercent(int percent) {
        Frontlight.setLevel(this, Frontlight.toLevel(percent));
        refresh();
    }

    private void refresh() {
        mUpdating = true;
        int percent = Frontlight.percent(this);
        mSwitch.setChecked(percent > 0);
        mBrightness.setProgress(percent);
        mValue.setText(percent + "%");
        mUpdating = false;
    }

    private TextView label(String s) {
        TextView t = text(s, 16);
        t.setPadding(0, dp(20), 0, dp(4));
        return t;
    }

    private TextView button(String s) {
        TextView t = text(s, 28);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        return t;
    }

    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.BLACK);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private abstract static class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar s) {}
        @Override public void onStopTrackingTouch(SeekBar s) {}
    }
}
