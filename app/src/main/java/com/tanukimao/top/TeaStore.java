package com.tanukimao.top;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Persists the user's tea catalog in SharedPreferences as a small JSON array. */
public final class TeaStore {
    private static final String PREF = "tea_catalog";
    private static final String KEY = "teas";

    private TeaStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF, 0);
    }

    public static synchronized List<TeaType> load(Context context) {
        SharedPreferences p = prefs(context);
        if (!p.contains(KEY)) {
            List<TeaType> defaults = defaultCatalog();
            save(context, defaults);
            return defaults;
        }
        List<TeaType> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(p.getString(KEY, "[]"));
            for (int i = 0; i < array.length(); i++) {
                TeaType tea = TeaType.fromJson(array.optJSONObject(i));
                if (tea != null) {
                    result.add(tea);
                }
            }
        } catch (Exception ignored) {
            // A broken settings entry behaves like an empty catalog; the user can add tea again.
        }
        return result;
    }

    public static synchronized void save(Context context, List<TeaType> teas) {
        JSONArray array = new JSONArray();
        for (TeaType tea : teas) {
            array.put(tea.toJson());
        }
        prefs(context).edit().putString(KEY, array.toString()).apply();
    }

    public static synchronized boolean upsert(Context context, TeaType tea) {
        List<TeaType> teas = load(context);
        for (int i = 0; i < teas.size(); i++) {
            if (teas.get(i).id.equals(tea.id)) {
                teas.set(i, tea);
                save(context, teas);
                return false;
            }
        }
        teas.add(tea);
        save(context, teas);
        return true;
    }

    public static synchronized boolean remove(Context context, String id) {
        List<TeaType> teas = load(context);
        for (int i = 0; i < teas.size(); i++) {
            if (teas.get(i).id.equals(id)) {
                teas.remove(i);
                save(context, teas);
                return true;
            }
        }
        return false;
    }

    public static TeaType find(Context context, String id) {
        for (TeaType tea : load(context)) {
            if (tea.id.equals(id)) {
                return tea;
            }
        }
        return null;
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }

    private static List<TeaType> defaultCatalog() {
        List<TeaType> list = new ArrayList<>();
        list.add(new TeaType(newId(), "茉莉", 8, 238));
        list.add(new TeaType(newId(), "红茶", 12, 238));
        return list;
    }
}
