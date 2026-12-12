package com.sookcha.paper.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.net.NetworkInfo;
import android.net.wifi.ScanResult;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Wi-Fi on/off and a network list: tap to connect (password if needed), tap the
 * connected or a saved network to disconnect or forget. WPA/WPA2-Personal, WEP
 * and open networks; enterprise (EAP) goes to Advanced settings.
 */
public class WifiActivity extends Activity {
    private static final int SEC_OPEN = 0, SEC_WEP = 1, SEC_PSK = 2, SEC_EAP = 3;

    private static final class Network {
        String ssid;
        int security;
        int level = -1;			// 0..4, -1 = not in range
        WifiConfiguration config;	// saved
        boolean connected;
        boolean connecting;
    }

    private WifiManager mWifi;
    private Switch mSwitch;
    private TextView mEmpty;
    private TextView mMac;
    private final List<Network> mNetworks = new ArrayList<>();
    private final Adapter mAdapter = new Adapter();
    private NetworkInfo mNetworkInfo;
    private boolean mUpdatingSwitch;

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (WifiManager.NETWORK_STATE_CHANGED_ACTION.equals(action)) {
                mNetworkInfo = intent.getParcelableExtra(WifiManager.EXTRA_NETWORK_INFO);
            } else if (WifiManager.SUPPLICANT_STATE_CHANGED_ACTION.equals(action)
                    && intent.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, 0)
                            == WifiManager.ERROR_AUTHENTICATING) {
                WifiInfo info = mWifi.getConnectionInfo();
                String ssid = info != null ? unquote(info.getSSID()) : "";
                Toast.makeText(WifiActivity.this, getString(R.string.wifi_wrong_password, ssid),
                        Toast.LENGTH_LONG).show();
            }
            update();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mWifi = getSystemService(WifiManager.class);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView title = text(getString(R.string.wifi), 20);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mSwitch = new Switch(this);
        mSwitch.setOnCheckedChangeListener((b, on) -> {
            if (mUpdatingSwitch) return;
            mWifi.setWifiEnabled(on);
        });
        top.addView(mSwitch);
        root.addView(top);
        View rule = new View(this);
        rule.setBackgroundColor(Color.BLACK);
        root.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        mEmpty = text("", 16);
        mEmpty.setPadding(dp(16), dp(24), dp(16), dp(24));
        root.addView(mEmpty);

        ListView list = new ListView(this);
        list.setAdapter(mAdapter);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setOnItemClickListener((parent, view, position, id) -> onTap(mNetworks.get(position)));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Network n = mNetworks.get(position);
            if (n.config == null) return false;
            showSavedMenu(n);
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View footRule = new View(this);
        footRule.setBackgroundColor(Color.BLACK);
        root.addView(footRule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        mMac = text("", 14);
        mMac.setPadding(dp(16), dp(10), dp(16), dp(10));
        mMac.setTextColor(0xFF444444);
        root.addView(mMac);
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter();
        f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        f.addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        f.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        f.addAction(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION);
        f.addAction(WifiManager.CONFIGURED_NETWORKS_CHANGED_ACTION);
        registerReceiver(mReceiver, f);
        if (mWifi.isWifiEnabled()) mWifi.startScan();
        update();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(mReceiver);
        super.onPause();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.scan).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0, 2, 0, R.string.add_hidden);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == 1) {
            if (mWifi.isWifiEnabled()) mWifi.startScan();
            return true;
        }
        if (item.getItemId() == 2) {
            showHiddenDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---- model ----

    private void update() {
        int state = mWifi.getWifiState();
        boolean on = state == WifiManager.WIFI_STATE_ENABLED || state == WifiManager.WIFI_STATE_ENABLING;
        mUpdatingSwitch = true;
        mSwitch.setChecked(on);
        mUpdatingSwitch = false;

        mNetworks.clear();
        if (state == WifiManager.WIFI_STATE_ENABLED) {
            buildList();
        }
        mEmpty.setVisibility(mNetworks.isEmpty() ? View.VISIBLE : View.GONE);
        mEmpty.setText(on ? R.string.wifi_none : R.string.wifi_turned_off);
        mAdapter.notifyDataSetChanged();
        String mac = Net.wifiMac(this);
        mMac.setText(getString(R.string.wifi_mac, mac != null ? mac : getString(R.string.unavailable)));
    }

    private void buildList() {
        Map<String, Network> byKey = new HashMap<>();
        List<WifiConfiguration> configs = mWifi.getConfiguredNetworks();
        if (configs != null) {
            for (WifiConfiguration c : configs) {
                Network n = new Network();
                n.ssid = unquote(c.SSID);
                if (TextUtils.isEmpty(n.ssid)) continue;
                n.security = security(c);
                n.config = c;
                byKey.put(n.ssid + "/" + n.security, n);
            }
        }
        List<ScanResult> results = mWifi.getScanResults();
        if (results != null) {
            for (ScanResult r : results) {
                if (TextUtils.isEmpty(r.SSID)) continue;
                int sec = security(r);
                String key = r.SSID + "/" + sec;
                Network n = byKey.get(key);
                if (n == null) {
                    n = new Network();
                    n.ssid = r.SSID;
                    n.security = sec;
                    byKey.put(key, n);
                }
                n.level = Math.max(n.level, WifiManager.calculateSignalLevel(r.level, 5));
            }
        }

        WifiInfo info = mWifi.getConnectionInfo();
        int currentId = info != null ? info.getNetworkId() : -1;
        boolean connected = mNetworkInfo != null ? mNetworkInfo.isConnected()
                : info != null && info.getSupplicantState() == SupplicantState.COMPLETED;
        for (Network n : byKey.values()) {
            if (n.config != null && n.config.networkId == currentId && currentId != -1) {
                n.connected = connected;
                n.connecting = !connected;
            }
        }
        mNetworks.addAll(byKey.values());
        Collections.sort(mNetworks, (a, b) -> {
            int ra = rank(a), rb = rank(b);
            if (ra != rb) return ra - rb;
            if (a.level != b.level) return b.level - a.level;
            return a.ssid.compareToIgnoreCase(b.ssid);
        });
    }

    private static int rank(Network n) {
        if (n.connected || n.connecting) return 0;
        if (n.level >= 0 && n.config != null) return 1;
        if (n.level >= 0) return 2;
        return 3;	// saved, out of range
    }

    private static int security(ScanResult r) {
        String caps = r.capabilities;
        if (caps.contains("EAP")) return SEC_EAP;
        if (caps.contains("PSK")) return SEC_PSK;
        if (caps.contains("WEP")) return SEC_WEP;
        return SEC_OPEN;
    }

    private static int security(WifiConfiguration c) {
        if (c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.WPA_PSK)) return SEC_PSK;
        if (c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.WPA_EAP)
                || c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.IEEE8021X)) return SEC_EAP;
        if (c.wepKeys[0] != null) return SEC_WEP;
        return SEC_OPEN;
    }

    static String unquote(String s) {
        if (s != null && s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    private static String quote(String s) {
        return "\"" + s + "\"";
    }

    // ---- actions ----

    private void onTap(Network n) {
        if (n.connected || n.connecting) {
            new AlertDialog.Builder(this).setTitle(n.ssid)
                    .setItems(new String[] { getString(R.string.disconnect), getString(R.string.forget) },
                            (d, which) -> {
                                if (which == 0) mWifi.disconnect();
                                else mWifi.forget(n.config.networkId, null);
                            })
                    .setNegativeButton(R.string.cancel, null).show();
        } else if (n.config != null) {
            mWifi.connect(n.config.networkId, null);
        } else if (n.security == SEC_EAP) {
            Toast.makeText(this, R.string.wifi_unsupported, Toast.LENGTH_LONG).show();
        } else if (n.security == SEC_OPEN) {
            connect(n.ssid, SEC_OPEN, null, false);
        } else {
            showPasswordDialog(n.ssid, n.security);
        }
    }

    private void showSavedMenu(Network n) {
        new AlertDialog.Builder(this).setTitle(n.ssid)
                .setItems(new String[] { getString(R.string.forget) },
                        (d, which) -> mWifi.forget(n.config.networkId, null))
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void showPasswordDialog(String ssid, int security) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        EditText password = passwordField();
        box.addView(password);
        box.addView(showPassword(password));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(ssid).setView(box)
                .setPositiveButton(R.string.connect, (d, w) ->
                        connect(ssid, security, password.getText().toString(), false))
                .setNegativeButton(R.string.cancel, null).create();
        dialog.show();
        password.requestFocus();
    }

    private void showHiddenDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        EditText name = new EditText(this);
        name.setHint(R.string.network_name);
        name.setSingleLine();
        box.addView(name);
        EditText password = passwordField();
        box.addView(password);
        box.addView(showPassword(password));
        new AlertDialog.Builder(this).setTitle(R.string.add_hidden).setView(box)
                .setPositiveButton(R.string.connect, (d, w) -> {
                    String ssid = name.getText().toString().trim();
                    String pw = password.getText().toString();
                    if (ssid.isEmpty()) return;
                    connect(ssid, pw.isEmpty() ? SEC_OPEN : SEC_PSK, pw, true);
                })
                .setNegativeButton(R.string.cancel, null).show();
    }

    private EditText passwordField() {
        EditText password = new EditText(this);
        password.setHint(R.string.wifi_password);
        password.setSingleLine();
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return password;
    }

    private CheckBox showPassword(EditText password) {
        CheckBox show = new CheckBox(this);
        show.setText(R.string.show_password);
        show.setOnCheckedChangeListener((b, checked) -> {
            password.setInputType(InputType.TYPE_CLASS_TEXT | (checked
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            password.setSelection(password.getText().length());
        });
        return show;
    }

    private void connect(String ssid, int security, String password, boolean hidden) {
        WifiConfiguration c = new WifiConfiguration();
        c.SSID = quote(ssid);
        c.hiddenSSID = hidden;
        switch (security) {
            case SEC_PSK:
                c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK);
                c.preSharedKey = password.matches("[0-9A-Fa-f]{64}") ? password : quote(password);
                break;
            case SEC_WEP:
                c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                c.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN);
                c.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED);
                int len = password.length();
                boolean hex = (len == 10 || len == 26 || len == 58) && password.matches("[0-9A-Fa-f]*");
                c.wepKeys[0] = hex ? password : quote(password);
                c.wepTxKeyIndex = 0;
                break;
            default:
                c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                break;
        }
        mWifi.connect(c, null);
    }

    // ---- list rows ----

    private class Adapter extends BaseAdapter {
        @Override public int getCount() { return mNetworks.size(); }
        @Override public Object getItem(int position) { return mNetworks.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            LinearLayout row;
            TextView name, summary;
            if (convert == null) {
                row = new LinearLayout(WifiActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                name = text("", 18);
                summary = text("", 14);
                summary.setTextColor(0xFF444444);
                row.addView(name);
                row.addView(summary);
            } else {
                row = (LinearLayout) convert;
                name = (TextView) row.getChildAt(0);
                summary = (TextView) row.getChildAt(1);
            }
            Network n = mNetworks.get(position);
            name.setText(n.ssid);
            StringBuilder s = new StringBuilder();
            if (n.connected) s.append(getString(R.string.wifi_connected));
            else if (n.connecting) s.append(getString(R.string.wifi_connecting));
            else if (n.config != null) s.append(getString(R.string.wifi_saved));
            if (s.length() > 0) s.append(" · ");
            s.append(getString(n.security == SEC_OPEN ? R.string.wifi_open : R.string.wifi_secured));
            if (n.level >= 0) {
                // Signal as filled/empty bars: plain glyphs, no icon animations.
                s.append("   ");
                for (int i = 0; i < 4; i++) s.append(i < n.level ? '▮' : '▯');
            }
            summary.setText(s);
            return row;
        }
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
}
