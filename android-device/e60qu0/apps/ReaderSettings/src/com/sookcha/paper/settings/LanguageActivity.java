package com.sookcha.paper.settings;

import android.app.Activity;
import android.os.Bundle;

import com.android.internal.app.LocalePicker;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** System language: the locales this build has resources for. */
public class LanguageActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final List<LocalePicker.LocaleInfo> locales =
                LocalePicker.getAllAssetLocales(this, false);
        Locale current = getResources().getConfiguration().getLocales().get(0);
        List<String[]> rows = new ArrayList<>();
        int checked = -1;
        for (int i = 0; i < locales.size(); i++) {
            Locale l = locales.get(i).getLocale();
            rows.add(new String[] { locales.get(i).getLabel() });
            if (checked < 0 && l.equals(current)) checked = i;
        }
        setContentView(ChoiceList.create(this, rows, checked, position -> {
            LocalePicker.updateLocale(locales.get(position).getLocale());
            finish();
        }));
    }
}
