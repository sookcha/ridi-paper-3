package com.sookcha.paper.settings;

import android.app.Activity;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.SystemProperties;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.SwitchPreference;
import android.provider.Settings;

/** Reader Settings home: one flat list of what an e-reader needs. */
public class SettingsActivity extends Activity {
    /** Read by PhoneWindowManager (RidiPageRefreshChord). */
    static final String PAGE_KEY_REFRESH = "ridi_page_key_refresh";
    /** Read by PhoneWindowManager.isLidSwitchEnabled(); default on. */
    static final String PROP_COVER_SLEEP = "persist.sys.enable_hallsensor";

    private static final int[] TIMEOUT_MINUTES = { 1, 2, 5, 10, 15, 30, 60 };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new MainFragment()).commit();
        }
    }

    public static class MainFragment extends PreferenceFragment {
        private Preference mWifi;
        private Preference mBluetooth;
        private Preference mFrontlight;
        private SwitchPreference mPageRefresh;
        private ListPreference mTimeout;
        private SwitchPreference mCover;

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            addPreferencesFromResource(R.xml.main);
            final Context c = getActivity();

            mWifi = findPreference("wifi");
            mWifi.setIntent(new Intent(c, WifiActivity.class));
            mBluetooth = findPreference("bluetooth");
            mBluetooth.setIntent(new Intent(c, BluetoothActivity.class));
            mFrontlight = findPreference("frontlight");
            mFrontlight.setIntent(new Intent(c, FrontlightActivity.class));
            findPreference("language").setIntent(new Intent(c, LanguageActivity.class));
            findPreference("date_time").setIntent(new Intent(c, DateTimeActivity.class));
            findPreference("about").setIntent(new Intent(c, AboutActivity.class));
            findPreference("advanced").setIntent(new Intent(Intent.ACTION_MAIN)
                    .setComponent(new ComponentName("com.android.settings",
                            "com.android.settings.Settings")));

            findPreference("recovery").setOnPreferenceClickListener(p -> {
                new android.app.AlertDialog.Builder(c)
                        .setTitle(R.string.recovery)
                        .setMessage(R.string.recovery_confirm)
                        .setPositiveButton(R.string.recovery_restart, (d, w) -> rebootToRecovery())
                        .setNegativeButton(R.string.cancel, null).show();
                return true;
            });

            mPageRefresh = (SwitchPreference) findPreference("page_key_refresh");
            mPageRefresh.setOnPreferenceChangeListener((p, value) -> {
                Settings.System.putInt(c.getContentResolver(), PAGE_KEY_REFRESH,
                        (Boolean) value ? 1 : 0);
                return true;
            });

            mCover = (SwitchPreference) findPreference("cover_sleep");
            mCover.setOnPreferenceChangeListener((p, value) -> {
                SystemProperties.set(PROP_COVER_SLEEP, (Boolean) value ? "true" : "false");
                return true;
            });

            mTimeout = (ListPreference) findPreference("screen_timeout");
            CharSequence[] names = new CharSequence[TIMEOUT_MINUTES.length + 1];
            CharSequence[] values = new CharSequence[TIMEOUT_MINUTES.length + 1];
            for (int i = 0; i < TIMEOUT_MINUTES.length; i++) {
                int m = TIMEOUT_MINUTES[i];
                names[i] = m == 60 ? getString(R.string.hour) : getString(R.string.minutes, m);
                values[i] = Integer.toString(m * 60000);
            }
            names[TIMEOUT_MINUTES.length] = getString(R.string.never);
            values[TIMEOUT_MINUTES.length] = Integer.toString(Integer.MAX_VALUE);
            mTimeout.setEntries(names);
            mTimeout.setEntryValues(values);
            mTimeout.setOnPreferenceChangeListener((p, value) -> {
                Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT,
                        Integer.parseInt((String) value));
                updateTimeout(Integer.parseInt((String) value));
                return true;
            });
        }

        @Override
        public void onResume() {
            super.onResume();
            Context c = getActivity();
            ContentResolver cr = c.getContentResolver();
            mWifi.setSummary(wifiSummary(c));
            mBluetooth.setSummary(bluetoothSummary());
            int percent = Frontlight.percent(c);
            mFrontlight.setSummary(percent == 0 ? getString(R.string.frontlight_summary_off)
                    : getString(R.string.frontlight_summary, percent));
            mPageRefresh.setChecked(Settings.System.getInt(cr, PAGE_KEY_REFRESH, 0) != 0);
            mCover.setChecked(SystemProperties.getBoolean(PROP_COVER_SLEEP, true));
            updateTimeout(Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 600000));
        }

        private void updateTimeout(int ms) {
            String value = Integer.toString(ms);
            mTimeout.setValue(value);
            CharSequence entry = mTimeout.getEntry();
            mTimeout.setSummary(entry != null ? entry
                    : getString(R.string.minutes, Math.max(1, ms / 60000)));
        }

        /** Sets the bootloader's "boot-recovery" flag in misc, then reboots. */
        private void rebootToRecovery() {
            try {
                android.os.IRecoverySystem rs = android.os.IRecoverySystem.Stub.asInterface(
                        android.os.ServiceManager.getService("recovery"));
                rs.rebootRecoveryWithCommand("--show_text\n");
            } catch (Exception e) {
                android.widget.Toast.makeText(getActivity(), e.toString(),
                        android.widget.Toast.LENGTH_LONG).show();
            }
        }

        private String bluetoothSummary() {
            android.bluetooth.BluetoothAdapter bt =
                    android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (bt == null || !bt.isEnabled()) return getString(R.string.bt_off);
            for (android.bluetooth.BluetoothDevice d : bt.getBondedDevices()) {
                if (d.isConnected()) {
                    return getString(R.string.bt_on_connected, BluetoothActivity.name(d));
                }
            }
            return getString(R.string.bt_on);
        }

                private String wifiSummary(Context c) {
            WifiManager wm = c.getSystemService(WifiManager.class);
            if (wm == null || !wm.isWifiEnabled()) return getString(R.string.wifi_off);
            WifiInfo info = wm.getConnectionInfo();
            String ssid = info != null ? WifiActivity.unquote(info.getSSID()) : null;
            if (info == null || info.getNetworkId() == -1 || ssid == null
                    || "<unknown ssid>".equals(ssid)) {
                return getString(R.string.wifi_on_disconnected);
            }
            return ssid;
        }
    }
}
