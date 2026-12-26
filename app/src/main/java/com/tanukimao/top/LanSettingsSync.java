package com.tanukimao.top;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The allow-listed settings that can be transferred by an explicit, manually
 * confirmed LAN settings sync. Device-only state and LAN controls live elsewhere.
 */
final class LanSettingsSync {
    static final String CAT_REMINDER = "reminder";
    static final String CAT_BALL = "ball";
    static final String CAT_BIG_TIMER = "big_timer";
    static final String CAT_MATERIALS = "materials";
    static final String CAT_POPUP = "popup";

    static final String[] CATEGORY_IDS = {
            CAT_REMINDER, CAT_BALL, CAT_BIG_TIMER, CAT_MATERIALS, CAT_POPUP
    };
    static final String[] CATEGORY_LABELS = {
            "报废提醒与播报", "悬浮球与菜单", "浮窗倒计时", "物料设置", "弹窗设置"
    };

    private LanSettingsSync() {
    }

    static boolean isKnownCategory(String id) {
        return CAT_REMINDER.equals(id) || CAT_BALL.equals(id)
                || CAT_BIG_TIMER.equals(id) || CAT_MATERIALS.equals(id)
                || CAT_POPUP.equals(id);
    }

    static String labelFor(String id) {
        for (int i = 0; i < CATEGORY_IDS.length; i++) {
            if (CATEGORY_IDS[i].equals(id)) {
                return CATEGORY_LABELS[i];
            }
        }
        return id;
    }

    /** Returns null when the array is empty, duplicated or contains an unknown category. */
    static List<String> parseCategories(JSONArray array) {
        if (array == null || array.length() == 0) {
            return null;
        }
        List<String> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            String id = array.optString(i, "");
            if (!isKnownCategory(id) || !seen.add(id)) {
                return null;
            }
            result.add(id);
        }
        return result;
    }

    static JSONArray toJson(List<String> categories) {
        JSONArray array = new JSONArray();
        if (categories == null) {
            return array;
        }
        for (String id : categories) {
            if (isKnownCategory(id)) {
                array.put(id);
            }
        }
        return array;
    }

    static JSONObject build(Context context, List<String> categories) {
        if (categories == null || categories.isEmpty()) {
            return null;
        }
        try {
            JSONObject data = new JSONObject();
            if (categories.contains(CAT_REMINDER)) {
                JSONObject item = new JSONObject();
                item.put("batch_enabled", AppConfig.batchEnabled(context));
                item.put("lead_minutes", AppConfig.leadMinutes(context));
                item.put("prompt_repeat", AppConfig.promptRepeatCount(context));
                item.put("task_panel_pinned", AppConfig.taskPanelPinned(context));
                data.put(CAT_REMINDER, item);
            }
            if (categories.contains(CAT_BALL)) {
                JSONObject item = new JSONObject();
                item.put("ball_scale", AppConfig.ballScale(context));
                item.put("ball_alpha", AppConfig.ballAlphaPercent(context));
                item.put("card_scale", AppConfig.cardScale(context));
                item.put("ball_hide_enabled", AppConfig.ballHideEnabled(context));
                item.put("ball_hide_seconds", AppConfig.ballHideSeconds(context));
                item.put("show_tea", AppConfig.showTea(context));
                item.put("show_custom", AppConfig.showCustom(context));
                item.put("show_batch", AppConfig.showBatch(context));
                data.put(CAT_BALL, item);
            }
            if (categories.contains(CAT_BIG_TIMER)) {
                JSONObject item = new JSONObject();
                item.put("big_timer_alpha", AppConfig.bigTimerAlphaPercent(context));
                item.put("big_timer_scale", AppConfig.bigTimerScalePercent(context));
                item.put("big_timer_bg_color", AppConfig.bigTimerBackgroundColor(context));
                item.put("big_timer_font_color", AppConfig.bigTimerFontColor(context));
                item.put("big_click_through", AppConfig.bigTimerClickThrough(context));
                data.put(CAT_BIG_TIMER, item);
            }
            if (categories.contains(CAT_MATERIALS)) {
                JSONArray teas = new JSONArray();
                for (TeaType tea : TeaStore.load(context)) {
                    teas.put(tea.toJson());
                }
                data.put(CAT_MATERIALS, teas);
            }
            if (categories.contains(CAT_POPUP)) {
                JSONObject item = new JSONObject();
                item.put("popup_enabled", AppConfig.popupEnabled(context));
                item.put("popup_scale", AppConfig.popupScalePercent(context));
                item.put("popup_alpha", AppConfig.popupAlphaPercent(context));
                item.put("popup_bg_color", AppConfig.popupBackgroundColor(context));
                data.put(CAT_POPUP, item);
            }
            return data;
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * Validates the whole selected set first, then applies it. A malformed
     * selected category leaves every local setting untouched.
     */
    static boolean apply(Context context, JSONObject data, List<String> categories) {
        if (data == null || categories == null || categories.isEmpty()) {
            return false;
        }
        for (String id : categories) {
            if (!isKnownCategory(id)) {
                return false;
            }
        }
        if (categories.contains(CAT_REMINDER) && !validReminder(data.optJSONObject(CAT_REMINDER))) {
            return false;
        }
        if (categories.contains(CAT_BALL) && !validBall(data.optJSONObject(CAT_BALL))) {
            return false;
        }
        if (categories.contains(CAT_BIG_TIMER)
                && !validBigTimer(data.optJSONObject(CAT_BIG_TIMER))) {
            return false;
        }
        if (categories.contains(CAT_POPUP)
                && !validPopup(data.optJSONObject(CAT_POPUP))) {
            return false;
        }
        List<TeaType> teas = null;
        if (categories.contains(CAT_MATERIALS)) {
            teas = parseMaterials(data.optJSONArray(CAT_MATERIALS));
            if (teas == null) {
                return false;
            }
        }

        if (categories.contains(CAT_REMINDER)) {
            JSONObject item = data.optJSONObject(CAT_REMINDER);
            AppConfig.setBatchEnabled(context, item.optBoolean("batch_enabled"));
            AppConfig.setLeadMinutes(context, item.optInt("lead_minutes"));
            AppConfig.setPromptRepeatCount(context, item.optInt("prompt_repeat"));
            if (item.has("task_panel_pinned")) {
                AppConfig.setTaskPanelPinned(context, item.optBoolean("task_panel_pinned"));
            }
        }
        if (categories.contains(CAT_BALL)) {
            JSONObject item = data.optJSONObject(CAT_BALL);
            AppConfig.setBallScale(context, item.optInt("ball_scale"));
            AppConfig.setBallAlphaPercent(context, item.optInt("ball_alpha"));
            AppConfig.setCardScale(context, item.optInt("card_scale"));
            AppConfig.setBallHideEnabled(context, item.optBoolean("ball_hide_enabled"));
            AppConfig.setBallHideSeconds(context, item.optInt("ball_hide_seconds"));
            AppConfig.setShowTea(context, item.optBoolean("show_tea"));
            AppConfig.setShowCustom(context, item.optBoolean("show_custom"));
            AppConfig.setShowBatch(context, item.optBoolean("show_batch"));
        }
        if (categories.contains(CAT_BIG_TIMER)) {
            JSONObject item = data.optJSONObject(CAT_BIG_TIMER);
            AppConfig.setBigTimerAlphaPercent(context, item.optInt("big_timer_alpha"));
            AppConfig.setBigTimerScalePercent(context, item.optInt("big_timer_scale"));
            AppConfig.setBigTimerBackgroundColor(context, item.optInt("big_timer_bg_color"));
            AppConfig.setBigTimerFontColor(context, item.optInt("big_timer_font_color"));
            AppConfig.setBigTimerClickThrough(context, item.optBoolean("big_click_through"));
        }
        if (categories.contains(CAT_POPUP)) {
            JSONObject item = data.optJSONObject(CAT_POPUP);
            AppConfig.setPopupEnabled(context, item.optBoolean("popup_enabled"));
            AppConfig.setPopupScalePercent(context, item.optInt("popup_scale"));
            AppConfig.setPopupAlphaPercent(context, item.optInt("popup_alpha"));
            AppConfig.setPopupBackgroundColor(context, item.optInt("popup_bg_color"));
        }
        if (teas != null) {
            TeaStore.save(context, teas);
        }
        return true;
    }

    private static boolean validReminder(JSONObject item) {
        if (item == null || bool(item, "batch_enabled") == null) {
            return false;
        }
        if (item.has("task_panel_pinned") && bool(item, "task_panel_pinned") == null) {
            return false;
        }
        Integer lead = integer(item, "lead_minutes");
        Integer repeat = integer(item, "prompt_repeat");
        if (lead == null || repeat == null) {
            return false;
        }
        return lead >= AppConfig.LEAD_MINUTES_MIN && lead <= AppConfig.LEAD_MINUTES_MAX
                && repeat >= AppConfig.PROMPT_REPEAT_MIN
                && repeat <= AppConfig.PROMPT_REPEAT_MAX;
    }

    private static boolean validBall(JSONObject item) {
        if (item == null || bool(item, "ball_hide_enabled") == null
                || bool(item, "show_tea") == null || bool(item, "show_custom") == null
                || bool(item, "show_batch") == null) {
            return false;
        }
        return inRange(integer(item, "ball_scale"), 70, 130)
                && inRange(integer(item, "ball_alpha"), 30, 100)
                && inRange(integer(item, "card_scale"), 70, 130)
                && inRange(integer(item, "ball_hide_seconds"),
                AppConfig.BALL_HIDE_SECONDS_MIN, AppConfig.BALL_HIDE_SECONDS_MAX);
    }

    private static boolean validBigTimer(JSONObject item) {
        if (item == null || bool(item, "big_click_through") == null) {
            return false;
        }
        return inRange(integer(item, "big_timer_alpha"),
                AppConfig.BIG_TIMER_ALPHA_MIN, AppConfig.BIG_TIMER_ALPHA_MAX)
                && inRange(integer(item, "big_timer_scale"),
                AppConfig.BIG_TIMER_SCALE_MIN, AppConfig.BIG_TIMER_SCALE_MAX)
                && integer(item, "big_timer_bg_color") != null
                && integer(item, "big_timer_font_color") != null;
    }

    private static boolean validPopup(JSONObject item) {
        if (item == null || bool(item, "popup_enabled") == null) {
            return false;
        }
        return inRange(integer(item, "popup_scale"),
                AppConfig.POPUP_SCALE_MIN, AppConfig.POPUP_SCALE_MAX)
                && inRange(integer(item, "popup_alpha"),
                AppConfig.POPUP_ALPHA_MIN, AppConfig.POPUP_ALPHA_MAX)
                && integer(item, "popup_bg_color") != null;
    }

    private static List<TeaType> parseMaterials(JSONArray array) {
        if (array == null || array.length() > 200) {
            return null;
        }
        List<TeaType> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            TeaType tea = TeaType.fromJson(array.optJSONObject(i));
            if (tea == null || !seen.add(tea.id)) {
                return null;
            }
            result.add(tea);
        }
        return result;
    }

    private static Boolean bool(JSONObject item, String key) {
        if (item == null || !item.has(key)) {
            return null;
        }
        Object value = item.opt(key);
        return value instanceof Boolean ? (Boolean) value : null;
    }

    private static Integer integer(JSONObject item, String key) {
        if (item == null || !item.has(key)) {
            return null;
        }
        Object value = item.opt(key);
        if (!(value instanceof Number)) {
            return null;
        }
        long number = ((Number) value).longValue();
        if (number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) {
            return null;
        }
        return (int) number;
    }

    private static boolean inRange(Integer value, int min, int max) {
        return value != null && value >= min && value <= max;
    }
}
