package com.tanukimao.top;

import android.content.Context;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

final class BatchStore {
    private static final String PREF = "batch_state";
    private static final String KEY = "batches";

    private BatchStore() {
    }

    static synchronized List<BatchItem> load(Context context) {
        List<BatchItem> result = new ArrayList<>();
        try {
            String text = context.getApplicationContext()
                    .getSharedPreferences(PREF, 0).getString(KEY, "[]");
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length(); i++) {
                BatchItem item = BatchItem.fromJson(array.optJSONObject(i));
                if (item != null) {
                    result.add(item);
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    static synchronized void save(Context context, List<BatchItem> batches) {
        JSONArray array = new JSONArray();
        for (BatchItem item : batches) {
            array.put(item.toJson());
        }
        context.getApplicationContext()
                .getSharedPreferences(PREF, 0).edit().putString(KEY, array.toString()).apply();
    }
}
