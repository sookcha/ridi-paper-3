package com.sookcha.paper.settings;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.provider.Settings;
import android.text.format.DateFormat;

import java.util.Calendar;
import java.util.TimeZone;

/** Network time, time zone, manual date/time, 12/24-hour clock. */
public class DateTimeActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new DateTimeFragment()).commit();
        }
    }

    public static class DateTimeFragment extends PreferenceFragment {
        private SwitchPreference mAuto;
        private Preference mZone;
        private Preference mDate;
        private Preference mTime;
        private SwitchPreference m24;

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            final Context c = getActivity();
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(c);
            setPreferenceScreen(screen);

            mAuto = new SwitchPreference(c);
            mAuto.setPersistent(false);
            mAuto.setTitle(R.string.auto_time);
            mAuto.setOnPreferenceChangeListener((p, v) -> {
                Settings.Global.putInt(c.getContentResolver(), Settings.Global.AUTO_TIME,
                        (Boolean) v ? 1 : 0);
                mDate.setEnabled(!(Boolean) v);
                mTime.setEnabled(!(Boolean) v);
                return true;
            });
            screen.addPreference(mAuto);

            mZone = new Preference(c);
            mZone.setTitle(R.string.time_zone);
            mZone.setIntent(new Intent(c, TimeZoneActivity.class));
            screen.addPreference(mZone);

            mDate = new Preference(c);
            mDate.setTitle(R.string.set_date);
            mDate.setOnPreferenceClickListener(p -> {
                Calendar now = Calendar.getInstance();
                new DatePickerDialog(c, (view, y, m, d) -> {
                    Calendar t = Calendar.getInstance();
                    t.set(y, m, d);
                    setTime(t);
                }, now.get(Calendar.YEAR), now.get(Calendar.MONTH),
                        now.get(Calendar.DAY_OF_MONTH)).show();
                return true;
            });
            screen.addPreference(mDate);

            mTime = new Preference(c);
            mTime.setTitle(R.string.set_time);
            mTime.setOnPreferenceClickListener(p -> {
                Calendar now = Calendar.getInstance();
                new TimePickerDialog(c, (view, h, m) -> {
                    Calendar t = Calendar.getInstance();
                    t.set(Calendar.HOUR_OF_DAY, h);
                    t.set(Calendar.MINUTE, m);
                    t.set(Calendar.SECOND, 0);
                    setTime(t);
                }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE),
                        DateFormat.is24HourFormat(c)).show();
                return true;
            });
            screen.addPreference(mTime);

            m24 = new SwitchPreference(c);
            m24.setPersistent(false);
            m24.setTitle(R.string.use_24_hour);
            m24.setOnPreferenceChangeListener((p, v) -> {
                Settings.System.putString(c.getContentResolver(), Settings.System.TIME_12_24,
                        (Boolean) v ? "24" : "12");
                Intent changed = new Intent(Intent.ACTION_TIME_CHANGED)
                        .addFlags(Intent.FLAG_RECEIVER_REPLACE_PENDING)
                        .putExtra(Intent.EXTRA_TIME_PREF_24_HOUR_FORMAT, (Boolean) v
                                ? Intent.EXTRA_TIME_PREF_VALUE_USE_24_HOUR
                                : Intent.EXTRA_TIME_PREF_VALUE_USE_12_HOUR);
                c.sendBroadcast(changed);
                getView().post(this::updateSummaries);
                return true;
            });
            screen.addPreference(m24);
        }

        @Override
        public void onResume() {
            super.onResume();
            ContentResolver cr = getActivity().getContentResolver();
            boolean auto = Settings.Global.getInt(cr, Settings.Global.AUTO_TIME, 1) != 0;
            mAuto.setChecked(auto);
            mDate.setEnabled(!auto);
            mTime.setEnabled(!auto);
            m24.setChecked(DateFormat.is24HourFormat(getActivity()));
            updateSummaries();
        }

        private void setTime(Calendar t) {
            getActivity().getSystemService(AlarmManager.class).setTime(t.getTimeInMillis());
            updateSummaries();
        }

        private void updateSummaries() {
            Context c = getActivity();
            if (c == null) return;
            java.util.Date now = new java.util.Date();
            TimeZone z = TimeZone.getDefault();
            mZone.setSummary(z.getDisplayName(z.inDaylightTime(now), TimeZone.LONG));
            mDate.setSummary(DateFormat.getLongDateFormat(c).format(now));
            mTime.setSummary(DateFormat.getTimeFormat(c).format(now));
        }
    }
}
