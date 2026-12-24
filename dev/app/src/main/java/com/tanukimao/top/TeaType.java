package com.tanukimao.top;

import org.json.JSONException;
import org.json.JSONObject;

/** A user-defined tea: how long to brew it and how long it stays usable afterwards. */
public final class TeaType {
    public String id;
    public String name;
    public int brewMinutes;
    public int keepMinutes;
    public boolean showInMenu;

    public TeaType(String id, String name, int brewMinutes, int keepMinutes) {
        this(id, name, brewMinutes, keepMinutes, true);
    }

    public TeaType(String id, String name, int brewMinutes, int keepMinutes, boolean showInMenu) {
        this.id = id;
        this.name = name;
        this.brewMinutes = brewMinutes;
        this.keepMinutes = keepMinutes;
        this.showInMenu = showInMenu;
    }

    public JSONObject toJson() {
        JSONObject result = new JSONObject();
        try {
            result.put("id", id);
            result.put("name", name);
            result.put("brewMinutes", brewMinutes);
            result.put("keepMinutes", keepMinutes);
            result.put("showInMenu", showInMenu);
        } catch (JSONException ignored) {
            // All values are plain strings and integers, so this is not expected.
        }
        return result;
    }

    public static TeaType fromJson(JSONObject json) {
        if (json == null) {
            return null;
        }
        String id = json.optString("id", "");
        String name = json.optString("name", "");
        int brew = json.optInt("brewMinutes", 0);
        int keep = json.optInt("keepMinutes", 0);
        boolean showInMenu = json.optBoolean("showInMenu", true);
        if (id.isEmpty() || name.isEmpty() || brew < 0 || brew > 1440 || keep < 1 || keep > 1440) {
            return null;
        }
        return new TeaType(id, name, brew, keep, showInMenu);
    }
}
