package com.sookcha.paper.settings;

import android.app.Activity;
import android.app.AlarmManager;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Region/City time zones, sorted by UTC offset. */
public class TimeZoneActivity extends Activity {
    private static final String[] REGIONS = { "Africa/", "America/", "Antarctica/", "Asia/",
            "Atlantic/", "Australia/", "Europe/", "Indian/", "Pacific/" };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final long now = System.currentTimeMillis();
        final List<TimeZone> zones = new ArrayList<>();
        for (String id : TimeZone.getAvailableIDs()) {
            for (String region : REGIONS) {
                if (id.startsWith(region)) {
                    zones.add(TimeZone.getTimeZone(id));
                    break;
                }
            }
        }
        Collections.sort(zones, (a, b) -> {
            int d = Integer.compare(a.getOffset(now), b.getOffset(now));
            return d != 0 ? d : city(a).compareTo(city(b));
        });
        String current = TimeZone.getDefault().getID();
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        List<String[]> rows = new ArrayList<>();
        int checked = -1;
        for (int i = 0; i < zones.size(); i++) {
            TimeZone z = zones.get(i);
            boolean dst = z.inDaylightTime(new java.util.Date(now));
            rows.add(new String[] { city(z), offset(z.getOffset(now)) + "  ·  "
                    + z.getDisplayName(dst, TimeZone.LONG, locale) });
            if (z.getID().equals(current)) checked = i;
        }
        setContentView(ChoiceList.create(this, rows, checked, position -> {
            getSystemService(AlarmManager.class).setTimeZone(zones.get(position).getID());
            finish();
        }));
    }

    private static String city(TimeZone z) {
        String id = z.getID();
        return id.substring(id.lastIndexOf('/') + 1).replace('_', ' ');
    }

    private static String offset(int ms) {
        int minutes = Math.abs(ms) / 60000;
        return String.format(Locale.ROOT, "GMT%c%02d:%02d", ms < 0 ? '-' : '+',
                minutes / 60, minutes % 60);
    }
}
