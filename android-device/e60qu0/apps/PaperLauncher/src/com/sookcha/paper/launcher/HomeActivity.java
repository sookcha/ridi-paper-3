package com.sookcha.paper.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * E-Ink home screen: a paged app grid (no scrolling, no animation), the date,
 * and buttons for the frontlight and Reader Settings. Page keys and horizontal
 * swipes flip pages.
 */
public class HomeActivity extends Activity {
    private static final int COLUMNS = 4;
    private static final int ROWS = 5;
    private static final int PER_PAGE = COLUMNS * ROWS;
    /** A clean (flashing) refresh every few page flips removes ghosting. */
    private static final int FLIPS_PER_FULL_REFRESH = 6;

    private static final String SETTINGS_PKG = "com.sookcha.paper.settings";
    /** Stock Settings stays installed but is reached from Reader Settings only. */
    private static final String STOCK_SETTINGS_PKG = "com.android.settings";

    private static final class App {
        final ComponentName component;
        final CharSequence label;
        final ResolveInfo info;
        Drawable icon;

        App(ComponentName component, CharSequence label, ResolveInfo info) {
            this.component = component;
            this.label = label;
            this.info = info;
        }
    }

    private final List<App> mApps = new ArrayList<>();
    private int mPage;
    private int mFlips;
    private boolean mResumed;
    private boolean mAppsDirty = true;

    private LinearLayout mRoot;
    private TextView mDate;
    private GridLayout mGrid;
    private TextView mPageLabel;
    private TextView mPrev;
    private TextView mNext;
    private GestureDetector mGestures;
    private boolean mFlung;

    private final BroadcastReceiver mPackageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            mAppsDirty = true;
            if (mResumed) {
                reloadApps();
            }
        }
    };

    private final BroadcastReceiver mDateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateDate();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildViews();
        setContentView(mRoot);

        IntentFilter pkg = new IntentFilter();
        pkg.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkg.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkg.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkg.addDataScheme("package");
        registerReceiver(mPackageReceiver, pkg);
        IntentFilter media = new IntentFilter();
        media.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE);
        media.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE);
        media.addAction(Intent.ACTION_LOCALE_CHANGED);
        registerReceiver(mPackageReceiver, media);

        // The date only; the status bar already shows the time, battery and Wi-Fi.
        IntentFilter date = new IntentFilter();
        date.addAction(Intent.ACTION_DATE_CHANGED);
        date.addAction(Intent.ACTION_TIME_CHANGED);
        date.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(mDateReceiver, date);

        mGestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) < dp(80) || Math.abs(dx) < Math.abs(dy) * 1.5f) return false;
                mFlung = true;
                flip(dx < 0 ? 1 : -1);
                return true;
            }
        });
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(mPackageReceiver);
        unregisterReceiver(mDateReceiver);
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        mResumed = true;
        updateDate();
        if (mAppsDirty) {
            reloadApps();
        }
    }

    @Override
    protected void onPause() {
        mResumed = false;
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already home: back to the first page.
        if (mPage != 0) {
            mPage = 0;
            showPage(true);
        }
    }

    @Override
    public void onBackPressed() {
        // Home has nowhere to go back to.
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            mFlung = false;
        }
        mGestures.onTouchEvent(ev);
        if (mFlung) {
            // A swipe must not also tap the icon it started on.
            MotionEvent cancel = MotionEvent.obtain(ev);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                flip(1);
                return true;
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_DPAD_LEFT:
                flip(-1);
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    // ---- views ----

    private void buildViews() {
        mRoot = new LinearLayout(this);
        mRoot.setOrientation(LinearLayout.VERTICAL);
        mRoot.setBackgroundColor(Color.WHITE);

        mDate = new TextView(this);
        mDate.setTextColor(Color.BLACK);
        mDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        mDate.setTypeface(Typeface.DEFAULT_BOLD);
        mDate.setPadding(dp(20), dp(14), dp(20), dp(12));
        mRoot.addView(mDate, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mRoot.addView(rule());

        mGrid = new GridLayout(this);
        mGrid.setColumnCount(COLUMNS);
        mGrid.setRowCount(ROWS);
        mGrid.setPadding(dp(8), dp(8), dp(8), dp(8));
        mRoot.addView(mGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        mRoot.addView(rule());
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setMinimumHeight(dp(56));

        TextView light = barButton(getString(R.string.frontlight));
        light.setOnClickListener(v -> openSettings("com.sookcha.paper.settings.FrontlightActivity"));
        bar.addView(light, new LinearLayout.LayoutParams(0, dp(56), 1f));

        mPrev = barButton("‹");
        mPrev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        mPrev.setContentDescription(getString(R.string.prev_page));
        mPrev.setOnClickListener(v -> flip(-1));
        bar.addView(mPrev, new LinearLayout.LayoutParams(dp(64), dp(56)));

        mPageLabel = new TextView(this);
        mPageLabel.setTextColor(Color.BLACK);
        mPageLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        mPageLabel.setGravity(Gravity.CENTER);
        bar.addView(mPageLabel, new LinearLayout.LayoutParams(dp(72), dp(56)));

        mNext = barButton("›");
        mNext.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        mNext.setContentDescription(getString(R.string.next_page));
        mNext.setOnClickListener(v -> flip(1));
        bar.addView(mNext, new LinearLayout.LayoutParams(dp(64), dp(56)));

        TextView settings = barButton(getString(R.string.settings));
        settings.setOnClickListener(v -> openSettings("com.sookcha.paper.settings.SettingsActivity"));
        bar.addView(settings, new LinearLayout.LayoutParams(0, dp(56), 1f));

        mRoot.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View rule() {
        View v = new View(this);
        v.setBackgroundColor(Color.BLACK);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return v;
    }

    private TextView barButton(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.BLACK);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    private void updateDate() {
        mDate.setText(DateUtils.formatDateTime(this, System.currentTimeMillis(),
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_WEEKDAY
                        | DateUtils.FORMAT_NO_YEAR));
    }

    // ---- apps ----

    private void reloadApps() {
        mAppsDirty = false;
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> found = pm.queryIntentActivities(main, 0);
        mApps.clear();
        for (ResolveInfo ri : found) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || pkg.equals(STOCK_SETTINGS_PKG)) continue;
            mApps.add(new App(new ComponentName(pkg, ri.activityInfo.name),
                    ri.loadLabel(pm), ri));
        }
        final Collator collator = Collator.getInstance();
        Collections.sort(mApps, (a, b) -> {
            // Reader Settings first, then alphabetical.
            boolean as = a.component.getPackageName().equals(SETTINGS_PKG);
            boolean bs = b.component.getPackageName().equals(SETTINGS_PKG);
            if (as != bs) return as ? -1 : 1;
            return collator.compare(a.label.toString(), b.label.toString());
        });
        mPage = Math.min(mPage, pageCount() - 1);
        showPage(false);
    }

    private int pageCount() {
        return Math.max(1, (mApps.size() + PER_PAGE - 1) / PER_PAGE);
    }

    private void flip(int delta) {
        int target = mPage + delta;
        if (target < 0 || target >= pageCount()) return;
        mPage = target;
        showPage(true);
    }

    private void showPage(boolean flipped) {
        mGrid.removeAllViews();
        int start = mPage * PER_PAGE;
        for (int i = 0; i < PER_PAGE; i++) {
            int index = start + i;
            View cell = index < mApps.size() ? appCell(mApps.get(index)) : new View(this);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(i / COLUMNS, 1f), GridLayout.spec(i % COLUMNS, 1f));
            lp.width = 0;
            lp.height = 0;
            mGrid.addView(cell, lp);
        }
        int pages = pageCount();
        mPageLabel.setText((mPage + 1) + " / " + pages);
        mPrev.setEnabled(mPage > 0);
        mPrev.setTextColor(mPage > 0 ? Color.BLACK : Color.LTGRAY);
        mNext.setEnabled(mPage < pages - 1);
        mNext.setTextColor(mPage < pages - 1 ? Color.BLACK : Color.LTGRAY);

        if (flipped) {
            // Whole-grid change: a grey-level partial update, and a clean
            // full refresh every few flips.
            boolean full = ++mFlips % FLIPS_PER_FULL_REFRESH == 0;
            mRoot.refreshScreen(View.EINK_WAVEFORM_MODE_GC16
                    | (full ? View.EINK_UPDATE_MODE_FULL : View.EINK_UPDATE_MODE_PARTIAL));
        }
    }

    private View appCell(final App app) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(4), dp(4), dp(4), dp(4));
        cell.setClickable(true);

        if (app.icon == null) {
            app.icon = app.info.loadIcon(getPackageManager());
        }
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(app.icon);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cell.addView(icon, new LinearLayout.LayoutParams(dp(60), dp(60)));

        TextView label = new TextView(this);
        label.setText(app.label);
        label.setTextColor(Color.BLACK);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        cell.addView(label, lp);

        cell.setOnClickListener(v -> launch(app));
        cell.setOnLongClickListener(v -> {
            showAppMenu(app);
            return true;
        });
        return cell;
    }

    private void launch(App app) {
        Intent intent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(app.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            // Disabled or removed since the list was built.
            mAppsDirty = true;
            reloadApps();
        }
    }

    private void showAppMenu(final App app) {
        final String pkg = app.component.getPackageName();
        final boolean removable = (app.info.activityInfo.applicationInfo.flags
                & ApplicationInfo.FLAG_SYSTEM) == 0;
        String[] items = removable
                ? new String[] { getString(R.string.app_info), getString(R.string.uninstall) }
                : new String[] { getString(R.string.app_info) };
        new AlertDialog.Builder(this)
                .setTitle(app.label)
                .setItems(items, (d, which) -> {
                    Uri uri = Uri.fromParts("package", pkg, null);
                    Intent intent = which == 0
                            ? new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
                            : new Intent(Intent.ACTION_DELETE, uri);
                    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                })
                .show();
    }

    private void openSettings(String activity) {
        Intent intent = new Intent().setClassName(SETTINGS_PKG, activity)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            // Reader Settings missing: fall back to stock Settings.
            startActivity(new Intent(Settings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }
}
