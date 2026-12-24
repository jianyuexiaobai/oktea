package com.tanukimao.top;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Small typed wrapper around the user-adjustable settings. */
public final class AppConfig {
    private static final String PREF = "settings";
    private static final String CLOCK_PREF = "mesh_identity";
    private static final String GUARD_PREF = "lan_settings_guard";
    private static final String KEY_BLOCKED_SETTINGS = "blocked_settings_devices";

    public static final int[] LEAD_OPTIONS = {1, 5, 15, 30, 45};
    public static final int WARN_RETRY_MS = 5 * 60 * 1000;
    public static final int PROMPT_REPEAT_MIN = 0;
    public static final int PROMPT_REPEAT_MAX = 20;
    public static final int PROMPT_REPEAT_DEFAULT = 5;
    public static final int BIG_TIMER_ALPHA_MIN = 20;
    public static final int BIG_TIMER_ALPHA_MAX = 100;
    public static final int BIG_TIMER_SCALE_MIN = 70;
    public static final int BIG_TIMER_SCALE_MAX = 130;
    public static final int BIG_TIMER_BG_DEFAULT = 0xFF0B3D36;
    public static final int BIG_TIMER_FONT_DEFAULT = 0xFFFFFFFF;
    public static final int BALL_HIDE_SECONDS_MIN = 1;
    public static final int BALL_HIDE_SECONDS_MAX = 3600;
    public static final int BALL_HIDE_SECONDS_DEFAULT = 30;
    public static final int LAN_HEARTBEAT_SECONDS_MIN = 1;
    public static final int LAN_HEARTBEAT_SECONDS_MAX = 3600;
    public static final int LAN_HEARTBEAT_SECONDS_DEFAULT = 60;

    private AppConfig() {
    }

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, 0);
    }

    private static int bounded(Context c, String key, int fallback, int min, int max) {
        int v = p(c).getInt(key, fallback);
        return Math.max(min, Math.min(max, v));
    }

    public static int ballScale(Context c) {
        return bounded(c, "ball_scale", 100, 70, 130);
    }

    public static void setBallScale(Context c, int v) {
        p(c).edit().putInt("ball_scale", Math.max(70, Math.min(130, v))).apply();
    }

    public static int ballAlphaPercent(Context c) {
        return bounded(c, "ball_alpha", 100, 30, 100);
    }

    public static void setBallAlphaPercent(Context c, int v) {
        p(c).edit().putInt("ball_alpha", Math.max(30, Math.min(100, v))).apply();
    }

    public static int ballHideSeconds(Context c) {
        return bounded(c, "ball_hide_seconds", BALL_HIDE_SECONDS_DEFAULT,
                BALL_HIDE_SECONDS_MIN, BALL_HIDE_SECONDS_MAX);
    }

    public static boolean ballHideEnabled(Context c) {
        return p(c).getBoolean("ball_hide_enabled", true);
    }

    public static void setBallHideEnabled(Context c, boolean v) {
        p(c).edit().putBoolean("ball_hide_enabled", v).apply();
    }

    public static void setBallHideSeconds(Context c, int v) {
        p(c).edit().putInt("ball_hide_seconds",
                Math.max(BALL_HIDE_SECONDS_MIN, Math.min(BALL_HIDE_SECONDS_MAX, v))).apply();
    }

    public static int cardScale(Context c) {
        return bounded(c, "card_scale", 100, 70, 130);
    }

    public static void setCardScale(Context c, int v) {
        p(c).edit().putInt("card_scale", Math.max(70, Math.min(130, v))).apply();
    }

    public static boolean batchEnabled(Context c) {
        return p(c).getBoolean("batch_enabled", true);
    }

    public static void setBatchEnabled(Context c, boolean v) {
        p(c).edit().putBoolean("batch_enabled", v).apply();
    }

    public static int leadMinutes(Context c) {
        int v = p(c).getInt("lead_minutes", 30);
        for (int option : LEAD_OPTIONS) {
            if (option == v) {
                return v;
            }
        }
        return 30;
    }

    public static void setLeadMinutes(Context c, int v) {
        p(c).edit().putInt("lead_minutes", v).apply();
    }

    /** Total prompt cycles for brew-done and nearing-expiry alerts; 0 means unlimited. */
    public static int promptRepeatCount(Context c) {
        return bounded(c, "prompt_repeat", PROMPT_REPEAT_DEFAULT,
                PROMPT_REPEAT_MIN, PROMPT_REPEAT_MAX);
    }

    public static void setPromptRepeatCount(Context c, int v) {
        p(c).edit().putInt("prompt_repeat",
                Math.max(PROMPT_REPEAT_MIN, Math.min(PROMPT_REPEAT_MAX, v))).apply();
    }

    /** Whether the user has chosen to keep the shared task panel visible. */
    public static boolean taskPanelOpened(Context c) {
        return p(c).getBoolean("task_panel_opened", false);
    }

    public static void setTaskPanelOpened(Context c, boolean v) {
        p(c).edit().putBoolean("task_panel_opened", v).apply();
    }

    public static int bigTimerAlphaPercent(Context c) {
        return bounded(c, "big_timer_alpha", 100,
                BIG_TIMER_ALPHA_MIN, BIG_TIMER_ALPHA_MAX);
    }

    public static void setBigTimerAlphaPercent(Context c, int v) {
        p(c).edit().putInt("big_timer_alpha",
                Math.max(BIG_TIMER_ALPHA_MIN, Math.min(BIG_TIMER_ALPHA_MAX, v))).apply();
    }

    public static int bigTimerScalePercent(Context c) {
        return bounded(c, "big_timer_scale", 100,
                BIG_TIMER_SCALE_MIN, BIG_TIMER_SCALE_MAX);
    }

    public static void setBigTimerScalePercent(Context c, int v) {
        p(c).edit().putInt("big_timer_scale",
                Math.max(BIG_TIMER_SCALE_MIN, Math.min(BIG_TIMER_SCALE_MAX, v))).apply();
    }

    public static int bigTimerBackgroundColor(Context c) {
        return p(c).getInt("big_timer_bg_color", BIG_TIMER_BG_DEFAULT);
    }

    public static void setBigTimerBackgroundColor(Context c, int color) {
        p(c).edit().putInt("big_timer_bg_color", color).apply();
    }

    public static int bigTimerFontColor(Context c) {
        return p(c).getInt("big_timer_font_color", BIG_TIMER_FONT_DEFAULT);
    }

    public static void setBigTimerFontColor(Context c, int color) {
        p(c).edit().putInt("big_timer_font_color", color).apply();
    }

    public static boolean bigTimerClickThrough(Context c) {
        return p(c).getBoolean("big_click_through", false);
    }

    public static void setBigTimerClickThrough(Context c, boolean v) {
        p(c).edit().putBoolean("big_click_through", v).apply();
    }

    public static boolean lanEnabled(Context c) {
        return p(c).getBoolean("lan_enabled", false);
    }

    public static void setLanEnabled(Context c, boolean v) {
        p(c).edit().putBoolean("lan_enabled", v).apply();
    }

    public static int lanHeartbeatSeconds(Context c) {
        return bounded(c, "lan_heartbeat_seconds", LAN_HEARTBEAT_SECONDS_DEFAULT,
                LAN_HEARTBEAT_SECONDS_MIN, LAN_HEARTBEAT_SECONDS_MAX);
    }

    public static void setLanHeartbeatSeconds(Context c, int v) {
        p(c).edit().putInt("lan_heartbeat_seconds",
                Math.max(LAN_HEARTBEAT_SECONDS_MIN,
                        Math.min(LAN_HEARTBEAT_SECONDS_MAX, v))).apply();
    }

    /** Whether this device may show a confirmation for an incoming settings offer. */
    public static boolean lanSettingsReceiveEnabled(Context c) {
        return p(c).getBoolean("lan_settings_receive_enabled", true);
    }

    public static void setLanSettingsReceiveEnabled(Context c, boolean v) {
        p(c).edit().putBoolean("lan_settings_receive_enabled", v).apply();
    }

    /** A device that is permanently refused for settings requests until manually removed. */
    public static final class BlockedLanDevice {
        public final String id;
        public final String name;
        public final String mac;

        BlockedLanDevice(String id, String name, String mac) {
            this.id = id == null ? "" : id;
            this.name = name == null ? "" : name;
            this.mac = mac == null ? "" : mac;
        }
    }

    private static JSONArray readBlockedSettings(Context c) {
        try {
            return new JSONArray(c.getApplicationContext()
                    .getSharedPreferences(GUARD_PREF, 0)
                    .getString(KEY_BLOCKED_SETTINGS, "[]"));
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private static void writeBlockedSettings(Context c, JSONArray array) {
        c.getApplicationContext().getSharedPreferences(GUARD_PREF, 0).edit()
                .putString(KEY_BLOCKED_SETTINGS, array.toString()).apply();
    }

    public static synchronized List<BlockedLanDevice> blockedLanDevices(Context c) {
        List<BlockedLanDevice> result = new ArrayList<>();
        JSONArray array = readBlockedSettings(c);
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String id = item.optString("id", "");
            if (id.isEmpty()) {
                continue;
            }
            result.add(new BlockedLanDevice(id, item.optString("name", ""),
                    item.optString("mac", "")));
        }
        return result;
    }

    public static synchronized boolean isLanSettingsBlocked(Context c, String id) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        JSONArray array = readBlockedSettings(c);
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item != null && id.equals(item.optString("id", ""))) {
                return true;
            }
        }
        return false;
    }

    /** Adds or refreshes the display metadata for a blocked device. */
    public static synchronized void blockLanSettingsDevice(Context c, String id,
                                                            String name, String mac) {
        if (id == null || id.isEmpty()) {
            return;
        }
        JSONArray source = readBlockedSettings(c);
        JSONArray result = new JSONArray();
        for (int i = 0; i < source.length(); i++) {
            JSONObject item = source.optJSONObject(i);
            if (item != null && !id.equals(item.optString("id", ""))) {
                result.put(item);
            }
        }
        try {
            JSONObject item = new JSONObject();
            item.put("id", id);
            item.put("name", name == null ? "" : name);
            item.put("mac", mac == null ? "" : mac);
            result.put(item);
        } catch (Exception ignored) {
        }
        writeBlockedSettings(c, result);
    }

    public static synchronized void unblockLanSettingsDevice(Context c, String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        JSONArray source = readBlockedSettings(c);
        JSONArray result = new JSONArray();
        for (int i = 0; i < source.length(); i++) {
            JSONObject item = source.optJSONObject(i);
            if (item != null && !id.equals(item.optString("id", ""))) {
                result.put(item);
            }
        }
        writeBlockedSettings(c, result);
    }

    public static boolean showTea(Context c) {
        return p(c).getBoolean("show_tea", true);
    }

    public static void setShowTea(Context c, boolean v) {
        p(c).edit().putBoolean("show_tea", v).apply();
    }

    public static boolean showCustom(Context c) {
        return p(c).getBoolean("show_custom", true);
    }

    public static void setShowCustom(Context c, boolean v) {
        p(c).edit().putBoolean("show_custom", v).apply();
    }

    public static boolean showBatch(Context c) {
        return p(c).getBoolean("show_batch", true);
    }

    public static void setShowBatch(Context c, boolean v) {
        p(c).edit().putBoolean("show_batch", v).apply();
    }

    /** Stable random id for this installation; used to break ties during LAN sync. */
    public static String deviceId(Context c) {
        SharedPreferences pref = c.getApplicationContext().getSharedPreferences(CLOCK_PREF, 0);
        String id = pref.getString("device_id", null);
        if (id == null || id.isEmpty()) {
            id = UUID.randomUUID().toString();
            pref.edit().putString("device_id", id).apply();
        }
        return id;
    }

    /**
     * Lamport clock: every local change receives a number larger than anything
     * this device has seen. Peers compare revisions, with device id as tiebreaker.
     */
    public static synchronized long nextRevision(Context c) {
        SharedPreferences pref = c.getApplicationContext().getSharedPreferences(CLOCK_PREF, 0);
        long value = pref.getLong("lamport", 0L) + 1L;
        pref.edit().putLong("lamport", value).apply();
        return value;
    }

    public static synchronized void observeRevision(Context c, long value) {
        if (value <= 0) {
            return;
        }
        SharedPreferences pref = c.getApplicationContext().getSharedPreferences(CLOCK_PREF, 0);
        if (value > pref.getLong("lamport", 0L)) {
            pref.edit().putLong("lamport", value).apply();
        }
    }

    public static long currentRevision(Context c) {
        return c.getApplicationContext().getSharedPreferences(CLOCK_PREF, 0).getLong("lamport", 0L);
    }

    public static void resetPositions(Context c) {
        c.getApplicationContext().getSharedPreferences("overlay_positions", 0).edit().clear().apply();
    }
}
