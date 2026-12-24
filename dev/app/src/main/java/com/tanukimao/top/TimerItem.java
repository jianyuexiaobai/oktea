package com.tanukimao.top;

import org.json.JSONException;
import org.json.JSONObject;

/** A countdown that can be created from a tea, or from the custom-minute keypad. */
public final class TimerItem {
    public static final String KIND_BREW = "brew";
    public static final String KIND_CUSTOM = "custom";

    public String id;
    public String name;
    public long endAt;
    public long totalMs;
    public String kind;
    public long rev;
    public String origin;
    public boolean deleted;
    public long updatedAt;
    /** Optional id of the expiry reminder row whose click started this brew timer. */
    public String sourceBatchId = "";

    public boolean isNewerThan(TimerItem other) {
        if (other == null) {
            return true;
        }
        if (rev != other.rev) {
            return rev > other.rev;
        }
        return origin != null && other.origin != null && origin.compareTo(other.origin) > 0;
    }

    public JSONObject toJson() {
        JSONObject result = new JSONObject();
        try {
            result.put("id", id);
            result.put("name", name);
            result.put("endAt", endAt);
            result.put("totalMs", totalMs);
            result.put("kind", kind);
            result.put("rev", rev);
            result.put("origin", origin);
            result.put("deleted", deleted);
            result.put("updatedAt", updatedAt);
            result.put("sourceBatchId", sourceBatchId == null ? "" : sourceBatchId);
        } catch (JSONException ignored) {
        }
        return result;
    }

    public static TimerItem fromJson(JSONObject json) {
        if (json == null) {
            return null;
        }
        TimerItem item = new TimerItem();
        item.id = json.optString("id", "");
        item.name = json.optString("name", "");
        item.endAt = json.optLong("endAt", 0L);
        item.totalMs = json.optLong("totalMs", 0L);
        item.kind = json.optString("kind", KIND_CUSTOM);
        item.rev = json.optLong("rev", 0L);
        item.origin = json.optString("origin", "");
        item.deleted = json.optBoolean("deleted", false);
        item.updatedAt = json.optLong("updatedAt", 0L);
        item.sourceBatchId = json.optString("sourceBatchId", "");
        if (item.sourceBatchId.length() > 80) {
            item.sourceBatchId = "";
        }
        if (item.id.isEmpty() || item.id.length() > 80 || item.name.isEmpty() || item.name.length() > 60
                || item.endAt <= 0L || item.totalMs <= 0L || item.rev <= 0L
                || item.origin.isEmpty() || item.origin.length() > 80) {
            return null;
        }
        if (!KIND_BREW.equals(item.kind) && !KIND_CUSTOM.equals(item.kind)) {
            return null;
        }
        return item;
    }
}
