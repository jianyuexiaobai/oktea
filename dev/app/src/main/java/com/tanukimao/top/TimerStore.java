package com.tanukimao.top;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

final class TimerStore {
    private static final String PREF = "timer_state";
    private static final String KEY = "timers";

    private TimerStore() {
    }

    static synchronized List<TimerItem> load(Context context) {
        List<TimerItem> result = new ArrayList<>();
        try {
            String text = context.getApplicationContext()
                    .getSharedPreferences(PREF, 0).getString(KEY, "[]");
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length(); i++) {
                TimerItem item = TimerItem.fromJson(array.optJSONObject(i));
                if (item != null) {
                    result.add(item);
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    static synchronized void save(Context context, List<TimerItem> timers) {
        JSONArray array = new JSONArray();
        for (TimerItem item : timers) {
            array.put(item.toJson());
        }
        context.getApplicationContext()
                .getSharedPreferences(PREF, 0).edit().putString(KEY, array.toString()).apply();
    }
}
