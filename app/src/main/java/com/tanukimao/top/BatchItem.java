package com.tanukimao.top;

import org.json.JSONException;
import org.json.JSONObject;

/** An expiry / scrap reminder. All state is derived from the timestamps and acks. */
public final class BatchItem {
    public String id;
    public String name;
    public long startAt;
    public long expireAt;
    public long warnAt;
    public long rev;
    public String origin;
    public boolean deleted;
    public long updatedAt;
    public boolean ackWarn;
    public long warnAckAt;
    /** 仅在报废提醒窗口点「我知道了」时记录，5 分钟后重新提醒；任务面板的整段静音仍用 ackWarn。 */
    public long popupAckAt;
    /** Brewing time captured from the tea type when this expiry countdown was created. */
    public int brewMinutes;
    public String teaId = "";

    public boolean isExpired(long now) {
        return now >= expireAt;
    }

    public boolean isWarning(long now) {
        return now >= warnAt && now < expireAt;
    }

    public boolean isPopupAckActive(long now) {
        return popupAckAt > 0L && now < popupAckAt + AppConfig.WARN_POPUP_RETRY_MS;
    }

    public boolean isNewerThan(BatchItem other) {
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
            result.put("startAt", startAt);
            result.put("expireAt", expireAt);
            result.put("warnAt", warnAt);
            result.put("rev", rev);
            result.put("origin", origin);
            result.put("deleted", deleted);
            result.put("updatedAt", updatedAt);
            result.put("ackWarn", ackWarn);
            result.put("warnAckAt", warnAckAt);
            result.put("popupAckAt", popupAckAt);
            result.put("brewMinutes", brewMinutes);
            result.put("teaId", teaId == null ? "" : teaId);
        } catch (JSONException ignored) {
        }
        return result;
    }

    public static BatchItem fromJson(JSONObject json) {
        if (json == null) {
            return null;
        }
        BatchItem item = new BatchItem();
        item.id = json.optString("id", "");
        item.name = json.optString("name", "");
        item.startAt = json.optLong("startAt", 0L);
        item.expireAt = json.optLong("expireAt", 0L);
        item.warnAt = json.optLong("warnAt", 0L);
        item.rev = json.optLong("rev", 0L);
        item.origin = json.optString("origin", "");
        item.deleted = json.optBoolean("deleted", false);
        item.updatedAt = json.optLong("updatedAt", 0L);
        item.ackWarn = json.optBoolean("ackWarn", false);
        item.warnAckAt = json.optLong("warnAckAt", 0L);
        item.popupAckAt = json.optLong("popupAckAt", 0L);
        item.brewMinutes = json.optInt("brewMinutes", 0);
        if (item.brewMinutes < 0 || item.brewMinutes > 1440) {
            item.brewMinutes = 0;
        }
        item.teaId = json.optString("teaId", "");
        if (item.teaId.length() > 80) {
            item.teaId = "";
        }
        if (item.id.isEmpty() || item.id.length() > 80 || item.name.isEmpty() || item.name.length() > 60
                || item.startAt <= 0L || item.expireAt <= item.startAt || item.warnAt < 0L
                || item.rev <= 0L || item.origin.isEmpty() || item.origin.length() > 80) {
            return null;
        }
        return item;
    }
}
