package com.sookcha.paper.settings;

import android.content.ContentResolver;
import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

/**
 * LM3630A frontlight. Brightness goes through the normal Android setting
 * (lights HAL maps 0..255 to sysfs 0..100; 0 turns the light off, which this
 * device's overlay allows). Warmth is the driver's colour mix: 0 = cool,
 * max_color = warm. init applies persist.sys.frontlight.color at boot.
 */
final class Frontlight {
    private static final String SYSFS = "/sys/class/backlight/lm3630a_led/";
    private static final String PROP_COLOR = "persist.sys.frontlight.color";
    /** Last non-zero level, restored when the light is switched back on. */
    private static final String KEY_LAST_LEVEL = "paper_frontlight_last_level";
    private static final int DEFAULT_LEVEL = 102;	// 40 %

    private Frontlight() {}

    static int level(Context c) {
        return Settings.System.getInt(c.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS, DEFAULT_LEVEL);
    }

    static int percent(Context c) {
        return toPercent(level(c));
    }

    static int toPercent(int level) {
        return Math.round(level * 100f / 255f);
    }

    static int toLevel(int percent) {
        return Math.round(Math.max(0, Math.min(100, percent)) * 255f / 100f);
    }

    static void setLevel(Context c, int level) {
        ContentResolver cr = c.getContentResolver();
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, level);
        if (level > 0) {
            Settings.System.putInt(cr, KEY_LAST_LEVEL, level);
        }
    }

    static void setOn(Context c, boolean on) {
        if (!on) {
            setLevel(c, 0);
            return;
        }
        int last = Settings.System.getInt(c.getContentResolver(), KEY_LAST_LEVEL, DEFAULT_LEVEL);
        setLevel(c, last > 0 ? last : DEFAULT_LEVEL);
    }

    static boolean hasWarmth() {
        return new File(SYSFS + "max_color").canRead();
    }

    static int maxWarmth() {
        return readInt(SYSFS + "max_color", 10);
    }

    static int warmth() {
        // The driver's value first: apps such as KOReader change warmth
        // through /dev/ntx_io without touching the saved property.
        return readInt(SYSFS + "color", SystemProperties.getInt(PROP_COLOR, 0));
    }

    static void setWarmth(int value) {
        int v = Math.max(0, Math.min(maxWarmth(), value));
        write(SYSFS + "color", Integer.toString(v));	// now
        SystemProperties.set(PROP_COLOR, Integer.toString(v));	// and after reboot
    }

    private static int readInt(String path, int fallback) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            return Integer.parseInt(r.readLine().trim());
        } catch (IOException | RuntimeException e) {
            return fallback;
        }
    }

    private static void write(String path, String value) {
        try (FileWriter w = new FileWriter(path)) {
            w.write(value);
        } catch (IOException e) {
            // init's property trigger writes it too.
        }
    }
}
