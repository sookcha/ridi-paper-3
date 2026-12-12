package com.sookcha.paper.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import java.net.NetworkInterface;
import java.util.Locale;

/** The Wi-Fi MAC address, remembered so it still shows while Wi-Fi is off. */
final class Net {
    private static final String PLACEHOLDER = "02:00:00:00:00:00";

    private Net() {}

    static String wifiMac(Context c) {
        String mac = null;
        WifiManager wm = c.getSystemService(WifiManager.class);
        WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
        if (info != null) mac = info.getMacAddress();
        if (!valid(mac)) mac = interfaceMac("wlan0");
        SharedPreferences prefs = c.getSharedPreferences("net", Context.MODE_PRIVATE);
        if (valid(mac)) {
            mac = mac.toUpperCase(Locale.ROOT);
            prefs.edit().putString("wifi_mac", mac).apply();
            return mac;
        }
        return prefs.getString("wifi_mac", null);
    }

    private static boolean valid(String mac) {
        return mac != null && mac.length() == 17 && !PLACEHOLDER.equals(mac);
    }

    private static String interfaceMac(String name) {
        try {
            NetworkInterface ni = NetworkInterface.getByName(name);
            byte[] b = ni != null ? ni.getHardwareAddress() : null;
            if (b == null || b.length != 6) return null;
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                if (i > 0) s.append(':');
                s.append(String.format(Locale.ROOT, "%02X", b[i] & 0xff));
            }
            return s.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
