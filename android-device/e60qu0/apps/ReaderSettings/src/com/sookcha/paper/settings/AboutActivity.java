package com.sookcha.paper.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.text.format.Formatter;

import java.util.Locale;

/** Read-only device facts. */
public class AboutActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new AboutFragment()).commit();
        }
    }

    public static class AboutFragment extends PreferenceFragment {
        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setPreferenceScreen(getPreferenceManager().createPreferenceScreen(getActivity()));
        }

        @Override
        public void onResume() {
            super.onResume();
            Context c = getActivity();
            PreferenceScreen s = getPreferenceScreen();
            s.removeAll();
            add(s, R.string.model, "RIDI Paper 3");
            add(s, R.string.android_version, Build.VERSION.RELEASE);
            add(s, R.string.build_number, Build.DISPLAY);
            add(s, R.string.kernel, System.getProperty("os.version"));

            Intent battery = c.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery != null) {
                int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100
                        / Math.max(1, battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
                int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
                boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING;
                add(s, R.string.battery, getString(charging ? R.string.battery_charging
                        : R.string.battery_level, level));
            }

            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            add(s, R.string.storage, getString(R.string.storage_free,
                    Formatter.formatFileSize(c, fs.getAvailableBytes()),
                    Formatter.formatFileSize(c, fs.getTotalBytes())));

            WifiManager wm = c.getSystemService(WifiManager.class);
            WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
            int ip = info != null ? info.getIpAddress() : 0;
            add(s, R.string.ip_address, ip == 0 ? getString(R.string.unavailable)
                    : String.format(Locale.ROOT, "%d.%d.%d.%d",
                            ip & 0xff, (ip >> 8) & 0xff, (ip >> 16) & 0xff, (ip >> 24) & 0xff));
            String mac = Net.wifiMac(c);
            add(s, R.string.mac_address, mac != null ? mac : getString(R.string.unavailable));
            android.bluetooth.BluetoothAdapter bt =
                    android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            String btAddr = bt != null ? bt.getAddress() : null;
            add(s, R.string.bt_address, btAddr != null && !"02:00:00:00:00:00".equals(btAddr)
                    ? btAddr : getString(R.string.unavailable));
        }

        private void add(PreferenceScreen s, int title, String value) {
            Preference p = new Preference(getActivity());
            p.setTitle(title);
            p.setSummary(value);
            p.setSelectable(false);
            s.addPreference(p);
        }
    }
}
