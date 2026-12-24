package com.tanukimao.top;

import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Owns the floating bubble, all overlay panels, the countdown/expiry data and
 * the hostless LAN mesh. The UI is built from plain framework views so the app
 * stays small and works down to API 21 without AndroidX.
 */
public class TimerService extends Service {
    public static final String ACTION_START = "com.tanukimao.top.action.START";
    public static final String ACTION_RELOAD = "com.tanukimao.top.action.RELOAD";
    public static final String ACTION_RESET_POSITIONS = "com.tanukimao.top.action.RESET_POSITIONS";
    public static final String ACTION_RESTORE_BALL = "com.tanukimao.top.action.RESTORE_BALL";
    public static final String ACTION_SETTINGS_APPLIED =
            "com.tanukimao.top.action.SETTINGS_APPLIED";

    private static final String TAG = "TeaTimerService";
    private static final String POSITION_PREF = "overlay_positions";
    private static final String NOTIFICATION_CHANNEL = "teatimer_running";
    private static final int NOTIFICATION_ID = 1001;
    private static final long TICK_MS = 500L;
    private static final long PROMPT_PAUSE_MS = 400L;
    private static final long BALL_LONG_PRESS_MS = 2000L;
    private static final long BALL_DOUBLE_TAP_MS = 300L;
    private static final int MAX_TIMERS = 10;
    private static final int MAX_BATCHES = 40;
    private static final long SETTINGS_OFFER_TIMEOUT_MS = 60000L;
    private static final long SETTINGS_APPLY_TIMEOUT_MS = 15000L;
    private static final long SETTINGS_TRANSFER_SEEN_MS = 10L * 60L * 1000L;
    private static final long TOMBSTONE_MAX_AGE_MS = 24L * 60L * 60L * 1000L;
    private static final int MAX_TOMBSTONE_TIMERS = 40;
    private static final int MAX_TOMBSTONE_BATCHES = 60;
    private static final int BIG_WARNING_BG = 0xFF4A2915;
    private static final int BIG_EXPIRED_BG = 0xFFB71C1C;
    private static final int BIG_BREW_DONE_BG = 0xFF1565C0;
    private static final int BIG_WARNING_TIME = 0xFFFFE08A;
    private static final int WARN_WINDOW_BG = 0xFF1E2530;
    private static final int WARN_WINDOW_TITLE = 0xFFFFC107;
    private static final int WARN_WINDOW_HINT = 0xFFAEB8C2;
    private static final int WARN_WINDOW_NAME = 0xFFF2F5F8;
    private static final int WARN_WINDOW_ACCENT = 0xFFEF5350;
    private static final int WARN_WINDOW_DOT = 0xFFEF5350;
    private static final int WARN_WINDOW_BTN_BG = 0xFF2C3744;
    private static final int WARN_WINDOW_BTN_TEXT = 0xFFE6EDF3;
    private static final int POPUP_LIGHT_BLUE = 0xFF81D4FA;
    private static final int POPUP_GREEN_BTN = 0xFF1E7B4F;
    private static final float BIG_TIMER_BASE_FACTOR = 0.85f;

    private static volatile TimerService sInstance;

    private Handler mainHandler;
    private WindowManager windowManager;
    private SharedPreferences positionPrefs;
    private final List<TimerItem> timers = new ArrayList<>();
    private final List<BatchItem> batches = new ArrayList<>();
    private final List<RowRef> rows = new ArrayList<>();
    private String alertUiSignature = "";
    private final Map<String, Integer> promptCounts = new HashMap<>();
    private long nextPromptAt;
    private boolean promptRoundActive;
    private boolean promptVoiceStarted;
    private int promptGeneration;
    private int batchAlarmLevel;
    private boolean taskCollapsed = true;
    private boolean customBatchFormVisible;
    private String customBatchNameDraft = "";
    private String customBatchTimeDraft = "";
    private EditText customBatchNameField;
    private EditText customBatchTimeField;
    private boolean temporarilyHidden;
    private boolean popupRefreshPaused;
    private boolean destroyed;
    private int screenW;
    private int screenH;
    private AlarmPlayer alarmPlayer;
    private VoicePrompter voicePrompter;
    private PowerManager.WakeLock wakeLock;
    private LanMesh mesh;
    private volatile String meshSnapshot = "";
    private final Map<String, Long> settingsTransfersSeen = new HashMap<>();
    private AlertDialog settingsOfferDialog;
    private String pendingOfferTransferId = "";
    private String pendingOfferSenderId = "";
    private String pendingOfferSenderName = "";
    private String pendingOfferSenderMac = "";
    private long pendingOfferDeadline;
    private String acceptedTransferId = "";
    private String acceptedSenderId = "";
    private String acceptedSenderName = "";
    private List<String> acceptedCategories;
    private long acceptedDeadline;
    private final Map<String, OutgoingSettings> outgoingSettings = new HashMap<>();

    private static final class OutgoingSettings {
        final String targetId;
        final String targetName;
        final List<String> categories;
        int phase;
        long deadline;

        OutgoingSettings(String targetId, String targetName,
                         List<String> categories, long deadline) {
            this.targetId = targetId;
            this.targetName = targetName;
            this.categories = categories;
            this.phase = 1;
            this.deadline = deadline;
        }
    }

    private final Runnable outgoingSettingsTimeout = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            java.util.Iterator<Map.Entry<String, OutgoingSettings>> iterator =
                    outgoingSettings.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, OutgoingSettings> entry = iterator.next();
                OutgoingSettings out = entry.getValue();
                if (now < out.deadline) {
                    continue;
                }
                iterator.remove();
                if (out.phase == 1) {
                    Toast.makeText(TimerService.this,
                            deviceLabel(out.targetName, out.targetId)
                                    + " 未确认，设置未发送", Toast.LENGTH_LONG).show();
                } else if (out.phase == 2) {
                    Toast.makeText(TimerService.this,
                            deviceLabel(out.targetName, out.targetId)
                                    + " 已接受，但未收到应用完成回执",
                            Toast.LENGTH_LONG).show();
                }
            }
            scheduleOutgoingSettingsTimeout();
        }
    };

    private ImageView ballView;
    private WindowManager.LayoutParams ballLp;
    private LinearLayout menuView;
    private WindowManager.LayoutParams menuLp;
    private LinearLayout teaView;
    private WindowManager.LayoutParams teaLp;
    private LinearLayout keypadView;
    private WindowManager.LayoutParams keypadLp;
    private TextView keypadDisplay;
    private final StringBuilder keypadInput = new StringBuilder();
    private LinearLayout taskView;
    private WindowManager.LayoutParams taskLp;
    private LinearLayout bigTimersView;
    private WindowManager.LayoutParams bigTimersLp;
    private final List<BigTimerRef> bigTimerRefs = new ArrayList<>();
    private LinearLayout warnWindowView;
    private WindowManager.LayoutParams warnWindowLp;
    private String warnWindowSignature = "";
    private final List<WarnRowRef> warnRows = new ArrayList<>();
    private LinearLayout expiredWindowView;
    private WindowManager.LayoutParams expiredWindowLp;
    private String expiredWindowSignature = "";
    private final List<WarnRowRef> expiredRows = new ArrayList<>();
    private LinearLayout brewDoneWindowView;
    private WindowManager.LayoutParams brewDoneWindowLp;
    private String brewDoneWindowSignature = "";
    private final Runnable restoreAfterTemporaryHideRunnable = new Runnable() {
        @Override
        public void run() {
            restoreAfterTemporaryHide();
        }
    };

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (destroyed) {
                return;
            }
            long now = System.currentTimeMillis();
            try {
                evaluateAlerts(now);
                updateRowTexts(now);
                updateWakeLock();
            } catch (Throwable t) {
                Log.e(TAG, "tick failed", t);
            }
            if (hasClockItems()) {
                mainHandler.postDelayed(this, TICK_MS);
            }
        }
    };

    private static final class RowRef {
        final boolean batch;
        final String id;
        final TextView detail;
        final TextView title;

        RowRef(boolean batch, String id, TextView title, TextView detail) {
            this.batch = batch;
            this.id = id;
            this.title = title;
            this.detail = detail;
        }
    }

    private static final class PromptCandidate {
        static final int KIND_CUSTOM_DONE = 0;
        static final int KIND_BREW_DONE = 1;
        static final int KIND_WARNING = 2;

        final String key;
        final String name;
        final int kind;

        PromptCandidate(String key, String name, int kind) {
            this.key = key;
            this.name = name;
            this.kind = kind;
        }
    }

    private static final class BigTimerRef {
        final String id;
        final boolean timer;
        final TextView label;
        final TextView countdown;
        final View card;
        int styleState = -1;

        BigTimerRef(String id, boolean timer, TextView label, TextView countdown, View card) {
            this.id = id;
            this.timer = timer;
            this.label = label;
            this.countdown = countdown;
            this.card = card;
        }
    }

    private static final class WarnRowRef {
        final String id;
        final TextView right;

        WarnRowRef(String id, TextView right) {
            this.id = id;
            this.right = right;
        }
    }

    // ------------------------------------------------------------------
    // Static entry points used by MainActivity
    // ------------------------------------------------------------------

    public static boolean isRunning() {
        return sInstance != null && !sInstance.destroyed;
    }

    /**
     * 打开弹窗设置对话框时暂停弹窗重建（保持当前弹窗可见，不隐藏；
     * 也避免重建的新窗口盖住对话框）；对话框关闭后恢复刷新。
     */
    public static void setPopupRefreshPaused(boolean paused) {
        TimerService s = sInstance;
        if (s == null || s.destroyed) {
            return;
        }
        s.popupRefreshPaused = paused;
        if (!paused) {
            s.refreshPopupWindows(System.currentTimeMillis());
        }
    }

    public static int peerCount() {
        return sInstance == null ? 0 : LanMesh.peerCount();
    }

    public static List<LanMesh.PeerInfo> lanPeerInfos() {
        if (sInstance == null || sInstance.mesh == null || sInstance.destroyed) {
            return new ArrayList<>();
        }
        return sInstance.mesh.peerInfos();
    }

    public static boolean requestImmediateStateSync() {
        if (sInstance == null || sInstance.mesh == null || sInstance.destroyed) {
            return false;
        }
        return sInstance.mesh.requestStateSync();
    }

    public static int immediateStateSyncResponses() {
        if (sInstance == null || sInstance.mesh == null) {
            return 0;
        }
        return sInstance.mesh.stateSyncResponseCount();
    }

    public static boolean requestLanSettingsSync(String[] targetIds, String[] categories) {
        if (sInstance == null || sInstance.destroyed
                || sInstance.mesh == null || targetIds == null || targetIds.length == 0
                || categories == null || categories.length == 0) {
            return false;
        }
        List<String> targets = new ArrayList<>();
        for (String targetId : targetIds) {
            if (targetId != null && !targetId.isEmpty() && !targets.contains(targetId)) {
                targets.add(targetId);
            }
        }
        if (targets.isEmpty()) {
            return false;
        }
        List<String> selected = new ArrayList<>();
        for (String category : categories) {
            if (LanSettingsSync.isKnownCategory(category) && !selected.contains(category)) {
                selected.add(category);
            }
        }
        if (selected.isEmpty()) {
            return false;
        }
        return sInstance.beginOutgoingSettingsSync(targets, selected);
    }

    public static void start(Context context) {
        Intent intent = new Intent(context, TimerService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, TimerService.class));
    }

    public static void reload(Context context) {
        if (sInstance != null) {
            context.startService(new Intent(context, TimerService.class).setAction(ACTION_RELOAD));
        }
    }

    public static void requestResetPositions(Context context) {
        if (sInstance != null) {
            context.startService(new Intent(context, TimerService.class)
                    .setAction(ACTION_RESET_POSITIONS));
        } else {
            AppConfig.resetPositions(context);
        }
    }

    public static int activeBatchCount(Context context) {
        if (sInstance != null) {
            return sInstance.countActiveBatches();
        }
        int count = 0;
        for (BatchItem item : BatchStore.load(context)) {
            if (!item.deleted) {
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------
    // Service lifecycle
    // ------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        taskCollapsed = !AppConfig.taskPanelOpened(this);
        mainHandler = new Handler(Looper.getMainLooper());
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        if (windowManager == null) {
            stopSelf();
            return;
        }
        positionPrefs = getSharedPreferences(POSITION_PREF, MODE_PRIVATE);
        refreshScreenMetrics();
        timers.addAll(TimerStore.load(this));
        batches.addAll(BatchStore.load(this));
        pruneTombstones();
        alarmPlayer = new AlarmPlayer(this);
        voicePrompter = new VoicePrompter(this);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "teatimer:active-timer");
            wakeLock.setReferenceCounted(false);
        }
        createNotificationChannel();
        startForegroundCompat();
        rebuildMeshSnapshot();
        applySettings(false);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_RELOAD.equals(action)) {
            applySettings(true);
        } else if (ACTION_RESET_POSITIONS.equals(action)) {
            resetPositions();
        } else if (ACTION_RESTORE_BALL.equals(action)) {
            restoreAfterTemporaryHide();
        } else if (ACTION_START.equals(action) || action == null) {
            applySettings(false);
        }
        return START_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        refreshScreenMetrics();
        clampWindows();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        if (mainHandler != null) {
            mainHandler.removeCallbacks(tickRunnable);
            mainHandler.removeCallbacks(restoreAfterTemporaryHideRunnable);
            mainHandler.removeCallbacks(outgoingSettingsTimeout);
        }
        if (settingsOfferDialog != null) {
            settingsOfferDialog.dismiss();
            settingsOfferDialog = null;
        }
        promptGeneration++;
        if (alarmPlayer != null) {
            alarmPlayer.release();
        }
        if (voicePrompter != null) {
            voicePrompter.release();
            voicePrompter = null;
        }
        if (mesh != null) {
            mesh.stop();
            mesh = null;
        }
        removeWindow(ballView);
        removeWindow(menuView);
        removeWindow(teaView);
        removeWindow(keypadView);
        removeWindow(taskView);
        removeWindow(bigTimersView);
        removeWindow(warnWindowView);
        removeWindow(expiredWindowView);
        removeWindow(brewDoneWindowView);
        ballView = null;
        menuView = null;
        teaView = null;
        keypadView = null;
        taskView = null;
        bigTimersView = null;
        bigTimersLp = null;
        bigTimerRefs.clear();
        warnWindowView = null;
        warnWindowLp = null;
        warnWindowSignature = "";
        warnRows.clear();
        expiredWindowView = null;
        expiredWindowLp = null;
        expiredWindowSignature = "";
        expiredRows.clear();
        brewDoneWindowView = null;
        brewDoneWindowLp = null;
        brewDoneWindowSignature = "";
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        try {
            stopForeground(true);
        } catch (Throwable ignored) {
        }
        if (sInstance == this) {
            sInstance = null;
        }
        super.onDestroy();
    }

    private void refreshScreenMetrics() {
        DisplayMetrics metrics = new DisplayMetrics();
        try {
            if (windowManager != null) {
                windowManager.getDefaultDisplay().getRealMetrics(metrics);
            } else {
                metrics = getResources().getDisplayMetrics();
            }
        } catch (Throwable ignored) {
            metrics = getResources().getDisplayMetrics();
        }
        screenW = metrics.widthPixels;
        screenH = metrics.heightPixels;
    }

    private void clampWindows() {
        if (ballView != null && ballLp != null) {
            ballLp.x = UiKit.clamp(ballLp.x, 0, Math.max(0, screenW - ballLp.width));
            ballLp.y = UiKit.clamp(ballLp.y, 0, Math.max(0, screenH - ballLp.height));
            try {
                windowManager.updateViewLayout(ballView, ballLp);
            } catch (Throwable ignored) {
            }
        }
        if (taskView != null && taskLp != null) {
            taskLp.x = UiKit.clamp(taskLp.x, 0, Math.max(0, screenW - taskLp.width));
            taskLp.y = UiKit.clamp(taskLp.y, 0, Math.max(0, screenH - dp(64)));
            try {
                windowManager.updateViewLayout(taskView, taskLp);
            } catch (Throwable ignored) {
            }
        }
        positionBigTimers();
        hideTransientPanels();
    }

    // ------------------------------------------------------------------
    // Foreground notification
    // ------------------------------------------------------------------

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel channel = new NotificationChannel(
                        NOTIFICATION_CHANNEL,
                        getString(R.string.service_channel_name),
                        NotificationManager.IMPORTANCE_LOW);
                channel.setDescription(getString(R.string.service_channel_desc));
                channel.setShowBadge(false);
                nm.createNotificationChannel(channel);
            }
        }
    }

    private void startForegroundCompat() {
        Intent launch = new Intent(this, MainActivity.class);
        launch.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, launch, piFlags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, NOTIFICATION_CHANNEL)
                : new Notification.Builder(this);
        builder.setSmallIcon(R.drawable.ic_stat_tea)
                .setContentTitle(getString(R.string.service_notification_title))
                .setContentText(getString(temporarilyHidden
                        ? R.string.service_notification_hidden_text
                        : R.string.service_notification_text))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setColor(UiKit.color(this, R.color.primary));
        if (temporarilyHidden) {
            Intent restore = new Intent(this, TimerService.class)
                    .setAction(ACTION_RESTORE_BALL);
            PendingIntent restoreIntent = PendingIntent.getService(this, 1, restore, piFlags);
            builder.addAction(R.drawable.ic_stat_tea,
                    getString(R.string.service_notification_restore_action), restoreIntent);
        }
        try {
            startForeground(NOTIFICATION_ID, builder.build());
        } catch (Throwable t) {
            Log.e(TAG, "startForeground failed", t);
        }
    }

    // ------------------------------------------------------------------
    // Settings, LAN snapshot and merging
    // ------------------------------------------------------------------

    private void applySettings(boolean closeTransient) {
        if (destroyed) {
            return;
        }
        if (closeTransient) {
            hideTransientPanels();
        }
        refreshScreenMetrics();
        if (ballView == null) {
            if (!createBall()) {
                return;
            }
        } else {
            updateBallAppearance();
        }
        if (AppConfig.lanEnabled(this)) {
            if (mesh == null) {
                mesh = new LanMesh(this, new LanMesh.Listener() {
                    @Override
                    public String snapshotJson() {
                        return meshSnapshot;
                    }

                    @Override
                    public void onRemoteSnapshot(JSONObject packet) {
                        handleRemoteSnapshot(packet);
                    }

                    @Override
                    public long heartbeatIntervalMs() {
                        return AppConfig.lanHeartbeatSeconds(TimerService.this) * 1000L;
                    }

                    @Override
                    public String deviceName() {
                        return TimerService.this.deviceName();
                    }

                    @Override
                    public String deviceMac() {
                        return localMacAddress();
                    }

                    @Override
                    public void onMeshEvent(JSONObject packet) {
                        handleMeshEvent(packet);
                    }
                });
                mesh.start();
            }
        } else if (mesh != null) {
            mesh.stop();
            mesh = null;
        }
        renderTaskPanel();
        ensureTicking();
    }

    private void hideTransientPanels() {
        hideMenu();
        hideTeaPanel();
        hideKeypad();
    }

    private void hideBallTemporarily() {
        if (destroyed || temporarilyHidden || !AppConfig.ballHideEnabled(this)) {
            return;
        }
        hideTransientPanels();
        hideAllPopupWindows();
        temporarilyHidden = true;
        mainHandler.removeCallbacks(restoreAfterTemporaryHideRunnable);
        mainHandler.postDelayed(restoreAfterTemporaryHideRunnable,
                Math.max(1, AppConfig.ballHideSeconds(this)) * 1000L);
        setOverlayVisibleForHide(ballView, ballLp, false);
        setOverlayVisibleForHide(taskView, taskLp, false);
        setOverlayVisibleForHide(bigTimersView, bigTimersLp, false);
        startForegroundCompat();
    }

    private void restoreAfterTemporaryHide() {
        if (destroyed || !temporarilyHidden) {
            return;
        }
        temporarilyHidden = false;
        setOverlayVisibleForHide(ballView, ballLp, true);
        setOverlayVisibleForHide(taskView, taskLp, true);
        setOverlayVisibleForHide(bigTimersView, bigTimersLp, true);
        syncBigTimerClickThrough();
        renderTaskPanel();
        startForegroundCompat();
    }

    private void setOverlayVisibleForHide(View view, WindowManager.LayoutParams lp,
                                         boolean visible) {
        if (view == null || lp == null) {
            return;
        }
        if (visible) {
            lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        view.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        try {
            windowManager.updateViewLayout(view, lp);
        } catch (Throwable ignored) {
        }
    }

    private void syncBigTimerClickThrough() {
        if (bigTimersLp == null) {
            return;
        }
        boolean passThrough = temporarilyHidden || AppConfig.bigTimerClickThrough(this);
        int flags = bigTimersLp.flags;
        if (passThrough) {
            flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        if (flags == bigTimersLp.flags) {
            return;
        }
        bigTimersLp.flags = flags;
        if (bigTimersView != null) {
            try {
                windowManager.updateViewLayout(bigTimersView, bigTimersLp);
            } catch (Throwable ignored) {
            }
        }
    }

    private void resetPositions() {
        if (positionPrefs != null) {
            positionPrefs.edit().clear().apply();
        }
        hideTransientPanels();
        if (ballView != null && ballLp != null) {
            ballLp.x = screenW - ballLp.width - dp(6);
            ballLp.y = screenH / 2 - ballLp.height / 2;
            ballLp.x = UiKit.clamp(ballLp.x, 0, Math.max(0, screenW - ballLp.width));
            ballLp.y = UiKit.clamp(ballLp.y, 0, Math.max(0, screenH - ballLp.height));
            try {
                windowManager.updateViewLayout(ballView, ballLp);
            } catch (Throwable ignored) {
            }
        }
        if (taskLp != null) {
            taskLp.x = dp(8);
            taskLp.y = dp(86);
            if (taskView != null) {
                try {
                    windowManager.updateViewLayout(taskView, taskLp);
                    if (taskLp.y + taskView.getHeight() > screenH) {
                        taskLp.y = Math.max(0, screenH - taskView.getHeight() - dp(8));
                        windowManager.updateViewLayout(taskView, taskLp);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        positionBigTimers();
        Toast.makeText(this, "悬浮球和面板位置已重置", Toast.LENGTH_SHORT).show();
    }

    private void rebuildMeshSnapshot() {
        try {
            JSONObject root = new JSONObject();
            root.put("v", 1);
            root.put("id", AppConfig.deviceId(this));
            root.put("name", deviceName());
            root.put("mac", localMacAddress());
            root.put("lamport", AppConfig.currentRevision(this));
            JSONArray ts = new JSONArray();
            for (TimerItem item : timers) {
                ts.put(item.toJson());
            }
            JSONArray bs = new JSONArray();
            for (BatchItem item : batches) {
                bs.put(item.toJson());
            }
            root.put("timers", ts);
            root.put("batches", bs);
            meshSnapshot = root.toString();
        } catch (JSONException e) {
            meshSnapshot = "";
        }
    }

    private String deviceName() {
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        String name = (manufacturer + " " + model).trim();
        if (name.length() == 0) {
            return "安卓设备";
        }
        return name.length() > 40 ? name.substring(0, 40) : name;
    }

    /**
     * Used only as display metadata. Android 6+ may hide the real Wi-Fi MAC,
     * so device_id remains the stable identity used by peer tracking and the
     * settings blacklist.
     */
    private String localMacAddress() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (ni == null || ni.isLoopback()) {
                    continue;
                }
                String name = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.ROOT);
                if (!name.contains("wlan") && !name.contains("wifi") && !name.startsWith("eth")) {
                    continue;
                }
                byte[] bytes = ni.getHardwareAddress();
                if (bytes == null || bytes.length != 6) {
                    continue;
                }
                boolean allZero = true;
                StringBuilder value = new StringBuilder();
                for (int i = 0; i < bytes.length; i++) {
                    if (bytes[i] != 0) {
                        allZero = false;
                    }
                    if (i > 0) {
                        value.append(':');
                    }
                    value.append(String.format(Locale.US, "%02X", bytes[i] & 0xff));
                }
                if (!allZero) {
                    return value.toString();
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private void handleRemoteSnapshot(JSONObject packet) {
        if (destroyed) {
            return;
        }
        try {
            if (packet.optInt("v", 0) != 1) {
                return;
            }
            String remoteId = packet.optString("id", "");
            if (remoteId.isEmpty() || remoteId.equals(AppConfig.deviceId(this))) {
                return;
            }
            AppConfig.observeRevision(this, packet.optLong("lamport", 0L));
            long now = System.currentTimeMillis();
            long maxEndAt = now + 7L * 24L * 60L * 60L * 1000L;
            boolean changed = false;
            boolean becameActive = false;

            JSONArray ts = packet.optJSONArray("timers");
            if (ts != null && ts.length() <= 200) {
                for (int i = 0; i < ts.length(); i++) {
                    TimerItem incoming = TimerItem.fromJson(ts.optJSONObject(i));
                    if (incoming == null) {
                        continue;
                    }
                    AppConfig.observeRevision(this, incoming.rev);
                    if (incoming.endAt > maxEndAt) {
                        continue;
                    }
                    TimerItem local = findTimer(incoming.id);
                    if (local == null) {
                        if (incoming.deleted) {
                            incoming.updatedAt = now;
                        }
                        timers.add(incoming);
                        changed = true;
                        if (!incoming.deleted) {
                            becameActive = true;
                        }
                    } else if (incoming.isNewerThan(local)) {
                        if (incoming.deleted) {
                            incoming.updatedAt = now;
                        }
                        copyTimer(incoming, local);
                        changed = true;
                        if (!incoming.deleted) {
                            becameActive = true;
                        }
                    }
                }
            }

            JSONArray bs = packet.optJSONArray("batches");
            if (bs != null && bs.length() <= 200) {
                for (int i = 0; i < bs.length(); i++) {
                    BatchItem incoming = BatchItem.fromJson(bs.optJSONObject(i));
                    if (incoming == null) {
                        continue;
                    }
                    AppConfig.observeRevision(this, incoming.rev);
                    if (incoming.expireAt > maxEndAt + 24L * 60L * 60L * 1000L) {
                        continue;
                    }
                    BatchItem local = findBatch(incoming.id);
                    if (local == null) {
                        if (incoming.deleted) {
                            incoming.updatedAt = now;
                        }
                        batches.add(incoming);
                        changed = true;
                        if (!incoming.deleted) {
                            becameActive = true;
                        }
                    } else if (incoming.isNewerThan(local)) {
                        if (incoming.deleted) {
                            incoming.updatedAt = now;
                        }
                        copyBatch(incoming, local);
                        changed = true;
                        if (!incoming.deleted) {
                            becameActive = true;
                        }
                    }
                }
            }

            // A deleted expiry reminder always takes its linked pre-make
            // timers with it, even when a stale remote snapshot still has one.
            for (BatchItem batch : batches) {
                if (batch.deleted && deleteLinkedTimers(batch.id, now)) {
                    changed = true;
                }
            }

            if (changed) {
                pruneTombstones();
                saveState();
                rebuildMeshSnapshot();
                renderTaskPanel();
                ensureTicking();
            }
        } catch (Throwable t) {
            Log.w(TAG, "bad remote snapshot", t);
        }
    }

    private static String shortDeviceId(String id) {
        if (id == null) {
            return "";
        }
        return id.length() <= 4 ? id : id.substring(id.length() - 4);
    }

    private static String deviceLabel(String name, String id) {
        String safeName = name == null ? "" : name.trim();
        if (safeName.isEmpty()) {
            safeName = "未知设备";
        }
        String suffix = shortDeviceId(id);
        return suffix.isEmpty() ? safeName : safeName + " · " + suffix;
    }

    private void handleMeshEvent(JSONObject packet) {
        if (destroyed || packet == null) {
            return;
        }
        String type = packet.optString("type", "");
        if ("settings_offer".equals(type)) {
            handleSettingsOffer(packet);
        } else if ("settings_accept".equals(type)) {
            handleSettingsAccept(packet);
        } else if ("settings_reject".equals(type)) {
            handleSettingsReject(packet);
        } else if ("settings_payload".equals(type)) {
            handleSettingsPayload(packet);
        } else if ("settings_result".equals(type)) {
            handleSettingsResult(packet);
        }
    }

    private boolean matchesPendingOffer(String senderId, String transferId) {
        return transferId != null && transferId.equals(pendingOfferTransferId)
                && senderId != null && senderId.equals(pendingOfferSenderId);
    }

    private boolean matchesAcceptedTransfer(String senderId, String transferId) {
        return transferId != null && transferId.equals(acceptedTransferId)
                && senderId != null && senderId.equals(acceptedSenderId);
    }

    private void clearPendingOffer() {
        pendingOfferTransferId = "";
        pendingOfferSenderId = "";
        pendingOfferSenderName = "";
        pendingOfferSenderMac = "";
        pendingOfferDeadline = 0L;
        settingsOfferDialog = null;
    }

    private void clearAcceptedSettings() {
        acceptedTransferId = "";
        acceptedSenderId = "";
        acceptedSenderName = "";
        acceptedCategories = null;
        acceptedDeadline = 0L;
    }

    private void clearOutgoingSettings() {
        if (mainHandler != null) {
            mainHandler.removeCallbacks(outgoingSettingsTimeout);
        }
        outgoingSettings.clear();
    }

    private void scheduleOutgoingSettingsTimeout() {
        if (mainHandler == null) {
            return;
        }
        mainHandler.removeCallbacks(outgoingSettingsTimeout);
        if (outgoingSettings.isEmpty()) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        long next = Long.MAX_VALUE;
        for (OutgoingSettings out : outgoingSettings.values()) {
            next = Math.min(next, out.deadline);
        }
        if (next != Long.MAX_VALUE) {
            mainHandler.postDelayed(outgoingSettingsTimeout,
                    Math.max(50L, next - now + 20L));
        }
    }

    private void handleSettingsOffer(final JSONObject packet) {
        final String senderId = packet.optString("id", "");
        final String transferId = packet.optString("transferId", "");
        if (senderId.isEmpty() || senderId.length() > 80
                || transferId.isEmpty() || transferId.length() > 80
                || senderId.equals(AppConfig.deviceId(this))) {
            return;
        }
        if (!AppConfig.deviceId(this).equals(packet.optString("targetId", ""))) {
            return;
        }
        if (mesh == null) {
            return;
        }
        final List<String> categories =
                LanSettingsSync.parseCategories(packet.optJSONArray("categories"));
        if (categories == null) {
            mesh.sendSettingsReject(senderId, transferId, "bad_request");
            return;
        }
        if (!AppConfig.lanSettingsReceiveEnabled(this)) {
            mesh.sendSettingsReject(senderId, transferId, "disabled");
            return;
        }
        if (AppConfig.isLanSettingsBlocked(this, senderId)) {
            mesh.sendSettingsReject(senderId, transferId, "blocked");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        java.util.Iterator<Map.Entry<String, Long>> seenIterator =
                settingsTransfersSeen.entrySet().iterator();
        while (seenIterator.hasNext()) {
            Map.Entry<String, Long> entry = seenIterator.next();
            if (now - entry.getValue() > SETTINGS_TRANSFER_SEEN_MS) {
                seenIterator.remove();
            }
        }
        if (settingsTransfersSeen.containsKey(transferId)) {
            return;
        }
        settingsTransfersSeen.put(transferId, now);
        if (!pendingOfferTransferId.isEmpty()
                || (!acceptedTransferId.isEmpty() && now <= acceptedDeadline)) {
            mesh.sendSettingsReject(senderId, transferId, "busy");
            return;
        }
        if (!acceptedTransferId.isEmpty()) {
            clearAcceptedSettings();
        }

        pendingOfferTransferId = transferId;
        pendingOfferSenderId = senderId;
        pendingOfferSenderName = packet.optString("name", "");
        pendingOfferSenderMac = packet.optString("mac", "");
        pendingOfferDeadline = now + SETTINGS_OFFER_TIMEOUT_MS;

        final String senderName = pendingOfferSenderName;
        final String senderMac = pendingOfferSenderMac;
        StringBuilder labels = new StringBuilder();
        for (String category : categories) {
            if (labels.length() > 0) {
                labels.append('\n');
            }
            labels.append("・").append(LanSettingsSync.labelFor(category));
        }
        StringBuilder message = new StringBuilder();
        message.append("设备：").append(deviceLabel(senderName, senderId));
        if (!senderMac.isEmpty()) {
            message.append("\nMAC：").append(senderMac);
        }
        message.append("\n\n请求同步以下设置：\n").append(labels);
        message.append("\n\n接受后将用这些设置覆盖本机所选大类，操作不可逆。");
        message.append("\n未选类别、本机计时和报废提醒不会受影响。");

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("设置同步请求")
                .setMessage(message.toString())
                .setNegativeButton("拒绝", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (!matchesPendingOffer(senderId, transferId)) {
                            return;
                        }
                        clearPendingOffer();
                        if (mesh != null) {
                            mesh.sendSettingsReject(senderId, transferId, "declined");
                        }
                    }
                })
                .setNeutralButton("拉黑并拒绝", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (!matchesPendingOffer(senderId, transferId)) {
                            return;
                        }
                        AppConfig.blockLanSettingsDevice(TimerService.this,
                                senderId, senderName, senderMac);
                        clearPendingOffer();
                        if (mesh != null) {
                            mesh.sendSettingsReject(senderId, transferId, "blocked");
                        }
                        Toast.makeText(TimerService.this,
                                "已拉黑该设备；它的后续设置同步请求不再弹窗",
                                Toast.LENGTH_LONG).show();
                        sendBroadcast(new Intent(ACTION_SETTINGS_APPLIED)
                                .setPackage(getPackageName()));
                    }
                })
                .setPositiveButton("接受并覆盖", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (!matchesPendingOffer(senderId, transferId)) {
                            return;
                        }
                        long clickAt = SystemClock.elapsedRealtime();
                        if (clickAt > pendingOfferDeadline) {
                            clearPendingOffer();
                            if (mesh != null) {
                                mesh.sendSettingsReject(senderId, transferId, "expired");
                            }
                            Toast.makeText(TimerService.this,
                                    "同步请求已过期，未应用任何设置", Toast.LENGTH_LONG).show();
                            return;
                        }
                        clearPendingOffer();
                        acceptedTransferId = transferId;
                        acceptedSenderId = senderId;
                        acceptedSenderName = senderName;
                        acceptedCategories = categories;
                        acceptedDeadline = clickAt + SETTINGS_APPLY_TIMEOUT_MS;
                        if (mesh == null || !mesh.sendSettingsAccept(senderId, transferId)) {
                            clearAcceptedSettings();
                            Toast.makeText(TimerService.this,
                                    "无法回接受确认，本次同步已取消", Toast.LENGTH_LONG).show();
                        } else {
                            Toast.makeText(TimerService.this,
                                    "已接受，等待发送端发送设置", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override
                    public void onCancel(DialogInterface d) {
                        if (!matchesPendingOffer(senderId, transferId)) {
                            return;
                        }
                        clearPendingOffer();
                        if (mesh != null) {
                            mesh.sendSettingsReject(senderId, transferId, "declined");
                        }
                    }
                })
                .create();
        try {
            dialog.getWindow().setType(Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);
        } catch (Throwable ignored) {
        }
        try {
            dialog.show();
            settingsOfferDialog = dialog;
        } catch (Throwable t) {
            Log.w(TAG, "settings offer dialog failed", t);
            clearPendingOffer();
            if (mesh != null) {
                mesh.sendSettingsReject(senderId, transferId, "dialog_failed");
            }
            Toast.makeText(this, "无法显示设置同步确认窗", Toast.LENGTH_LONG).show();
        }
    }

    private OutgoingSettings outgoingFor(String senderId, String transferId, int phase) {
        OutgoingSettings out = outgoingSettings.get(transferId);
        if (out == null || out.phase != phase || !out.targetId.equals(senderId)) {
            return null;
        }
        return out;
    }

    private void handleSettingsAccept(JSONObject packet) {
        String senderId = packet.optString("id", "");
        String transferId = packet.optString("transferId", "");
        OutgoingSettings out = outgoingFor(senderId, transferId, 1);
        if (out == null) {
            return;
        }
        if (SystemClock.elapsedRealtime() > out.deadline) {
            return;
        }
        JSONObject data = LanSettingsSync.build(this, out.categories);
        if (data == null || mesh == null
                || !mesh.sendSettingsPayload(senderId, transferId, data)) {
            outgoingSettings.remove(transferId);
            scheduleOutgoingSettingsTimeout();
            Toast.makeText(this, deviceLabel(out.targetName, senderId)
                            + " 设置数据发送失败，请确认对方仍在线",
                    Toast.LENGTH_LONG).show();
            return;
        }
        out.phase = 2;
        out.deadline = SystemClock.elapsedRealtime() + SETTINGS_APPLY_TIMEOUT_MS;
        scheduleOutgoingSettingsTimeout();
        Toast.makeText(this, deviceLabel(out.targetName, senderId)
                + " 已接受，正在发送设置…", Toast.LENGTH_SHORT).show();
    }

    private void handleSettingsReject(JSONObject packet) {
        String senderId = packet.optString("id", "");
        String transferId = packet.optString("transferId", "");
        OutgoingSettings out = outgoingFor(senderId, transferId, 1);
        if (out == null) {
            return;
        }
        String targetName = out.targetName;
        String reason = packet.optString("error", "");
        outgoingSettings.remove(transferId);
        scheduleOutgoingSettingsTimeout();
        String text;
        if ("blocked".equals(reason)) {
            text = deviceLabel(targetName, senderId) + " 已拉黑本机或已拒绝，设置未发送";
        } else {
            text = deviceLabel(targetName, senderId) + " 拒绝了设置同步，设置未发送";
        }
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void handleSettingsPayload(JSONObject packet) {
        String senderId = packet.optString("id", "");
        String transferId = packet.optString("transferId", "");
        if (!matchesAcceptedTransfer(senderId, transferId)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now > acceptedDeadline) {
            clearAcceptedSettings();
            if (mesh != null) {
                mesh.sendSettingsResult(senderId, transferId, false, "expired");
            }
            Toast.makeText(this, "设置同步请求已过期，未应用任何设置",
                    Toast.LENGTH_LONG).show();
            return;
        }
        List<String> categories = acceptedCategories;
        String senderName = acceptedSenderName;
        boolean ok = categories != null && LanSettingsSync.apply(this,
                packet.optJSONObject("data"), categories);
        if (!ok) {
            clearAcceptedSettings();
            if (mesh != null) {
                mesh.sendSettingsResult(senderId, transferId, false, "invalid");
            }
            Toast.makeText(this, "设置数据无效，未应用任何设置",
                    Toast.LENGTH_LONG).show();
            return;
        }
        try {
            applySettings(true);
        } catch (Throwable t) {
            Log.w(TAG, "apply remote settings failed", t);
        }
        clearAcceptedSettings();
        if (mesh != null) {
            mesh.sendSettingsResult(senderId, transferId, true, null);
        }
        sendBroadcast(new Intent(ACTION_SETTINGS_APPLIED).setPackage(getPackageName()));
        Toast.makeText(this, "已应用来自 " + deviceLabel(senderName, senderId)
                + " 的 " + categories.size() + " 类设置", Toast.LENGTH_LONG).show();
    }

    private void handleSettingsResult(JSONObject packet) {
        String senderId = packet.optString("id", "");
        String transferId = packet.optString("transferId", "");
        OutgoingSettings out = outgoingFor(senderId, transferId, 2);
        if (out == null) {
            return;
        }
        boolean ok = packet.optBoolean("ok", false);
        String targetName = out.targetName;
        outgoingSettings.remove(transferId);
        scheduleOutgoingSettingsTimeout();
        if (ok) {
            Toast.makeText(this, deviceLabel(targetName, senderId) + " 已应用设置",
                    Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, deviceLabel(targetName, senderId)
                    + " 应用设置失败："
                    + packet.optString("error", "数据无效"), Toast.LENGTH_LONG).show();
        }
    }

    private boolean beginOutgoingSettingsSync(List<String> targetIds, List<String> categories) {
        if (!outgoingSettings.isEmpty()) {
            Toast.makeText(this, "已有设置同步尚未结束，请等待它完成", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (mesh == null) {
            return false;
        }
        Map<String, LanMesh.PeerInfo> online = new HashMap<>();
        for (LanMesh.PeerInfo peer : mesh.peerInfos()) {
            online.put(peer.id, peer);
        }
        long now = SystemClock.elapsedRealtime();
        int sent = 0;
        for (String targetId : targetIds) {
            LanMesh.PeerInfo peer = online.get(targetId);
            if (peer == null) {
                continue;
            }
            String transferId = UUID.randomUUID().toString();
            if (!mesh.sendSettingsOffer(targetId, transferId, categories)) {
                continue;
            }
            outgoingSettings.put(transferId,
                    new OutgoingSettings(targetId, peer.name, new ArrayList<>(categories),
                            now + SETTINGS_OFFER_TIMEOUT_MS));
            sent++;
        }
        if (sent == 0) {
            Toast.makeText(this, "所选设备已离线或请求发送失败，请等待重新发现",
                    Toast.LENGTH_LONG).show();
            return false;
        }
        scheduleOutgoingSettingsTimeout();
        int skipped = targetIds.size() - sent;
        Toast.makeText(this, "已向 " + sent + " 台活动设备发送设置同步请求"
                        + (skipped > 0 ? "（" + skipped + " 台无法发送）" : "")
                        + "，等待对方确认",
                Toast.LENGTH_LONG).show();
        return true;
    }

    private static void copyTimer(TimerItem from, TimerItem to) {
        to.name = from.name;
        to.endAt = from.endAt;
        to.totalMs = from.totalMs;
        to.kind = from.kind;
        to.rev = from.rev;
        to.origin = from.origin;
        to.deleted = from.deleted;
        to.updatedAt = from.updatedAt;
        to.sourceBatchId = from.sourceBatchId == null ? "" : from.sourceBatchId;
    }

    private static void copyBatch(BatchItem from, BatchItem to) {
        to.name = from.name;
        to.startAt = from.startAt;
        to.expireAt = from.expireAt;
        to.warnAt = from.warnAt;
        to.rev = from.rev;
        to.origin = from.origin;
        to.deleted = from.deleted;
        to.updatedAt = from.updatedAt;
        to.ackWarn = from.ackWarn;
        to.warnAckAt = from.warnAckAt;
        to.popupAckAt = from.popupAckAt;
        to.brewMinutes = from.brewMinutes;
        to.teaId = from.teaId == null ? "" : from.teaId;
    }

    private void pruneTombstones() {
        long now = System.currentTimeMillis();
        java.util.Iterator<TimerItem> it = timers.iterator();
        while (it.hasNext()) {
            TimerItem item = it.next();
            if (item.deleted && (item.updatedAt <= 0L || now - item.updatedAt > TOMBSTONE_MAX_AGE_MS)) {
                it.remove();
            }
        }
        java.util.Iterator<BatchItem> bit = batches.iterator();
        while (bit.hasNext()) {
            BatchItem item = bit.next();
            if (item.deleted && (item.updatedAt <= 0L || now - item.updatedAt > TOMBSTONE_MAX_AGE_MS)) {
                bit.remove();
            }
        }
        trimTombstones(timers, MAX_TOMBSTONE_TIMERS);
        trimTombstones(batches, MAX_TOMBSTONE_BATCHES);
    }

    private static <T> void trimTombstones(List<T> list, int max) {
        int deleted = 0;
        for (T item : list) {
            if ((item instanceof TimerItem && ((TimerItem) item).deleted)
                    || (item instanceof BatchItem && ((BatchItem) item).deleted)) {
                deleted++;
            }
        }
        while (deleted > max) {
            int oldest = -1;
            long oldestAt = Long.MAX_VALUE;
            for (int i = 0; i < list.size(); i++) {
                T item = list.get(i);
                boolean isDeleted = item instanceof TimerItem
                        ? ((TimerItem) item).deleted : ((BatchItem) item).deleted;
                long at = item instanceof TimerItem
                        ? ((TimerItem) item).updatedAt : ((BatchItem) item).updatedAt;
                if (isDeleted && at < oldestAt) {
                    oldestAt = at;
                    oldest = i;
                }
            }
            if (oldest < 0) {
                return;
            }
            list.remove(oldest);
            deleted--;
        }
    }

    private void saveState() {
        TimerStore.save(this, timers);
        BatchStore.save(this, batches);
    }

    /** Call after any local mutation so disk, LAN and UI are updated together. */
    private void afterLocalChange() {
        pruneTombstones();
        saveState();
        rebuildMeshSnapshot();
        if (mesh != null) {
            mesh.requestBroadcast();
        }
        renderTaskPanel();
        ensureTicking();
    }

    // ------------------------------------------------------------------
    // Alert state machine and tick scheduling
    // ------------------------------------------------------------------

    private boolean hasClockItems() {
        for (TimerItem item : timers) {
            if (!item.deleted) {
                return true;
            }
        }
        if (AppConfig.batchEnabled(this)) {
            for (BatchItem item : batches) {
                if (!item.deleted) {
                    return true;
                }
            }
        }
        return false;
    }

    private void ensureTicking() {
        if (destroyed || mainHandler == null) {
            return;
        }
        mainHandler.removeCallbacks(tickRunnable);
        mainHandler.post(tickRunnable);
    }

    private void evaluateAlerts(long now) {
        List<PromptCandidate> prompts = new ArrayList<>();
        for (TimerItem item : timers) {
            if (!item.deleted && now >= item.endAt) {
                prompts.add(new PromptCandidate("t:" + item.id, item.name,
                        TimerItem.KIND_BREW.equals(item.kind)
                                ? PromptCandidate.KIND_BREW_DONE
                                : PromptCandidate.KIND_CUSTOM_DONE));
            }
        }

        int nextBatchAlarmLevel = 0;
        if (AppConfig.batchEnabled(this)) {
            for (BatchItem item : batches) {
                if (item.deleted) {
                    continue;
                }
                if (now >= item.expireAt) {
                    nextBatchAlarmLevel = 2;
                } else if (now >= item.warnAt && !item.ackWarn && !item.isPopupAckActive(now)) {
                    prompts.add(new PromptCandidate("b:" + item.id, item.name,
                            PromptCandidate.KIND_WARNING));
                }
            }
        }

        String signature = buildAlertSignature(now);
        boolean uiChanged = !signature.equals(alertUiSignature);
        if (uiChanged) {
            alertUiSignature = signature;
            renderTaskPanel();
        }

        if (nextBatchAlarmLevel > 0) {
            cleanupPromptCounts(prompts);
            if (batchAlarmLevel != nextBatchAlarmLevel) {
                cancelPromptPlayback();
                Log.i(TAG, "batch alarm loop: expired");
                alarmPlayer.playBatchAlarm(true);
                batchAlarmLevel = nextBatchAlarmLevel;
            }
            return;
        }
        if (batchAlarmLevel != 0) {
            batchAlarmLevel = 0;
            alarmPlayer.stop();
            Log.i(TAG, "batch alarm loop stopped");
            nextPromptAt = 0L;
        }

        if (prompts.isEmpty()) {
            if (promptRoundActive
                    || (voicePrompter != null && !voicePrompter.isIdle())) {
                cancelPromptPlayback();
            }
            promptCounts.clear();
            return;
        }

        cleanupPromptCounts(prompts);
        for (PromptCandidate candidate : prompts) {
            if (!promptCounts.containsKey(candidate.key)) {
                promptCounts.put(candidate.key, 0);
            }
        }

        long elapsed = SystemClock.elapsedRealtime();
        if (promptRoundActive && promptVoiceStarted
                && (voicePrompter == null || voicePrompter.isIdle())) {
            promptRoundActive = false;
            promptVoiceStarted = false;
            nextPromptAt = elapsed + PROMPT_PAUSE_MS;
        }

        int repeatLimit = AppConfig.promptRepeatCount(this);
        boolean hasRemainingRound = false;
        for (PromptCandidate candidate : prompts) {
            Integer count = promptCounts.get(candidate.key);
            if (count != null && (repeatLimit == 0 || count < repeatLimit)) {
                hasRemainingRound = true;
                break;
            }
        }
        if (!promptRoundActive && hasRemainingRound && elapsed >= nextPromptAt) {
            startPromptRound(prompts, elapsed, repeatLimit);
        }
    }

    /**
     * Only alert state is included here, not the ticking countdown text. A
     * change means the task panel rows need rebuilding (new alert, newly
     * expired or a handled row).
     */
    private String buildAlertSignature(long now) {
        StringBuilder signature = new StringBuilder();
        for (TimerItem item : timers) {
            if (!item.deleted && now >= item.endAt) {
                signature.append('T').append(item.id).append(';');
            }
        }
        if (AppConfig.batchEnabled(this)) {
            for (BatchItem item : batches) {
                if (item.deleted) {
                    continue;
                }
                if (now >= item.expireAt) {
                    signature.append('E').append(item.id).append(';');
                } else if (now >= item.warnAt) {
                    signature.append('W').append(item.id).append(';');
                }
            }
        }
        return signature.toString();
    }

    private void cleanupPromptCounts(List<PromptCandidate> prompts) {
        if (promptCounts.isEmpty()) {
            return;
        }
        Set<String> live = new HashSet<>();
        for (PromptCandidate candidate : prompts) {
            live.add(candidate.key);
        }
        Iterator<Map.Entry<String, Integer>> iterator = promptCounts.entrySet().iterator();
        while (iterator.hasNext()) {
            if (!live.contains(iterator.next().getKey())) {
                iterator.remove();
            }
        }
    }

    /**
     * One prompt round: short prompt tone, then 100 ms later the tea voice
     * (bundled recording for 茉莉/红茶, system Chinese TTS for other names).
     * The number of rounds comes from the user-adjustable prompt repeat setting.
     */
    private void startPromptRound(List<PromptCandidate> prompts, long elapsed,
                                  int repeatLimit) {
        final List<PromptCandidate> spoken = new ArrayList<>();
        StringBuilder logNames = new StringBuilder();
        for (PromptCandidate candidate : prompts) {
            Integer count = promptCounts.get(candidate.key);
            if (count != null && (repeatLimit == 0 || count < repeatLimit)) {
                promptCounts.put(candidate.key, count + 1);
                spoken.add(candidate);
                if (candidate.kind != PromptCandidate.KIND_CUSTOM_DONE) {
                    if (logNames.length() > 0) {
                        logNames.append(',');
                    }
                    logNames.append(candidate.kind == PromptCandidate.KIND_WARNING
                            ? "临期:" : "预制:");
                    logNames.append(candidate.name).append('#').append(count + 1);
                }
            }
        }
        if (spoken.isEmpty()) {
            return;
        }

        final int generation = ++promptGeneration;
        promptRoundActive = true;
        promptVoiceStarted = false;
        if (logNames.length() > 0) {
            Log.i(TAG, "prompt round: " + logNames);
        }
        alarmPlayer.playPromptTone(new Runnable() {
            @Override
            public void run() {
                if (generation != promptGeneration || destroyed) {
                    return;
                }
                promptVoiceStarted = true;
                if (voicePrompter == null) {
                    return;
                }
                voicePrompter.clearQueue();
                for (PromptCandidate candidate : spoken) {
                    if (candidate.kind == PromptCandidate.KIND_BREW_DONE) {
                        voicePrompter.addTeaDone(candidate.name);
                    } else if (candidate.kind == PromptCandidate.KIND_WARNING) {
                        voicePrompter.addWarning();
                    }
                }
                voicePrompter.startQueue();
            }
        });
        // `elapsed` is deliberately taken by the caller's current tick; the
        // next round waits for the voice to finish plus a short pause.
        nextPromptAt = elapsed;
    }

    /**
     * Stops the current prompt/voice and lets the next evaluation decide
     * whether another alert (for example another expired batch) should
     * immediately start again. Also used when the local user marks an item
     * as handled.
     */
    private void cancelPromptPlayback() {
        promptGeneration++;
        promptRoundActive = false;
        promptVoiceStarted = false;
        if (voicePrompter != null) {
            voicePrompter.clearQueue();
        }
        alarmPlayer.stop();
        batchAlarmLevel = 0;
        nextPromptAt = 0L;
    }

    private void updateWakeLock() {
        if (wakeLock == null) {
            return;
        }
        try {
            if (hasClockItems()) {
                if (!wakeLock.isHeld()) {
                    wakeLock.acquire();
                }
            } else if (wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Data mutations
    // ------------------------------------------------------------------

    private TimerItem findTimer(String id) {
        for (TimerItem item : timers) {
            if (item.id.equals(id)) {
                return item;
            }
        }
        return null;
    }

    private BatchItem findBatch(String id) {
        for (BatchItem item : batches) {
            if (item.id.equals(id)) {
                return item;
            }
        }
        return null;
    }

    private int countActiveBatches() {
        int count = 0;
        for (BatchItem item : batches) {
            if (!item.deleted) {
                count++;
            }
        }
        return count;
    }

    private boolean addTimerLocal(String name, long durationMs, String kind) {
        return addTimerLocal(name, durationMs, kind, "");
    }

    private boolean addTimerLocal(String name, long durationMs, String kind, String sourceBatchId) {
        int active = 0;
        for (TimerItem item : timers) {
            if (!item.deleted) {
                active++;
            }
        }
        if (active >= MAX_TIMERS) {
            Toast.makeText(this, "最多同时运行 10 个计时", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (durationMs <= 0L) {
            return false;
        }
        long now = System.currentTimeMillis();
        TimerItem item = new TimerItem();
        item.id = UUID.randomUUID().toString();
        item.name = name;
        item.endAt = now + durationMs;
        item.totalMs = durationMs;
        item.kind = kind;
        item.rev = AppConfig.nextRevision(this);
        item.origin = AppConfig.deviceId(this);
        item.deleted = false;
        item.updatedAt = now;
        item.sourceBatchId = sourceBatchId == null ? "" : sourceBatchId;
        timers.add(item);
        afterLocalChange();
        return true;
    }

    private boolean hasActiveBrewForBatch(String batchId) {
        if (batchId == null || batchId.isEmpty()) {
            return false;
        }
        for (TimerItem item : timers) {
            if (!item.deleted && batchId.equals(item.sourceBatchId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Mark every pre-make timer linked to this reminder as deleted. The
     * caller is responsible for saving/broadcasting the combined change.
     */
    private boolean deleteLinkedTimers(String batchId, long now) {
        if (batchId == null || batchId.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (TimerItem timer : timers) {
            if (!timer.deleted && batchId.equals(timer.sourceBatchId)) {
                timer.deleted = true;
                timer.rev = AppConfig.nextRevision(this);
                timer.origin = AppConfig.deviceId(this);
                timer.updatedAt = now;
                changed = true;
            }
        }
        return changed;
    }

    /** True once this reminder has ever had a pre-make timer, including a cancelled one. */
    private boolean hasBrewHistoryForBatch(String batchId) {
        if (batchId == null || batchId.isEmpty()) {
            return false;
        }
        for (TimerItem item : timers) {
            if (batchId.equals(item.sourceBatchId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reminder rows with the same material name get #1, #2, ... suffixes in
     * the same expiry order as the task panel. A lone row keeps the plain name.
     */
    private String batchDisplayName(BatchItem target) {
        if (target == null) {
            return "";
        }
        List<BatchItem> peers = new ArrayList<>();
        for (BatchItem item : batches) {
            if (!item.deleted && item.name.equals(target.name)) {
                peers.add(item);
            }
        }
        if (peers.size() <= 1) {
            return target.name;
        }
        Collections.sort(peers, new Comparator<BatchItem>() {
            @Override
            public int compare(BatchItem a, BatchItem b) {
                return Long.compare(a.expireAt, b.expireAt);
            }
        });
        for (int index = 0; index < peers.size(); index++) {
            if (peers.get(index).id.equals(target.id)) {
                return target.name + "#" + (index + 1);
            }
        }
        return target.name;
    }

    private int brewMinutesForBatch(BatchItem batch) {
        if (batch == null) {
            return 0;
        }
        if (batch.brewMinutes >= 1 && batch.brewMinutes <= 1440) {
            return batch.brewMinutes;
        }
        // Compatibility for reminders created by a build before brewMinutes
        // was stored on the batch: match the tea catalog by name.
        for (TeaType tea : TeaStore.load(this)) {
            if (tea.name.equals(batch.name)) {
                return tea.brewMinutes;
            }
        }
        return 0;
    }

    /**
     * The user taps an existing expiry countdown to start its brewing timer.
     * The batch stays alive; only the associated brew timer is created.
     */
    private boolean startBrewFromBatch(BatchItem batch) {
        if (batch == null || batch.deleted) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now >= batch.expireAt) {
            Toast.makeText(this, "这条报废倒计时已过期，不能开始预制", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (hasActiveBrewForBatch(batch.id)) {
            Toast.makeText(this, "这条报废倒计时的预制计时已经开始了", Toast.LENGTH_SHORT).show();
            return false;
        }
        int minutes = brewMinutesForBatch(batch);
        if (minutes < 1) {
            Toast.makeText(this, "这条报废倒计时没有预制时间，请从预制重新生成",
                    Toast.LENGTH_SHORT).show();
            return false;
        }
        boolean ok = addTimerLocal(batch.name, minutes * 60000L, TimerItem.KIND_BREW, batch.id);
        if (ok) {
            Toast.makeText(this, "已开始：" + batchDisplayName(batch) + " 预制 " + minutes + " 分钟",
                    Toast.LENGTH_SHORT).show();
        }
        return ok;
    }

    /**
     * Tapping a large reminder card starts the pre-make timer once. Once a
     * linked pre-make timer has ever existed (even if cancelled or deleted),
     * tapping this card again is silently ignored. The task panel's own
     * "点此开始预制" logic is intentionally left untouched.
     */
    private void startBrewFromBigCard(String batchId) {
        BatchItem batch = findBatch(batchId);
        if (batch == null || batch.deleted) {
            return;
        }
        if (hasBrewHistoryForBatch(batchId)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now >= batch.expireAt || brewMinutesForBatch(batch) < 1) {
            return;
        }
        startBrewFromBatch(batch);
    }

    private String addBatchLocal(String name, int minutes, int brewMinutes, String teaId) {
        if (!AppConfig.batchEnabled(this)) {
            return "请先在设置里启用报废提醒";
        }
        if (name == null || name.trim().isEmpty()) {
            return "请输入名称";
        }
        if (minutes < 1 || minutes > 1440) {
            return "到期时间需在 1—1440 分钟之间";
        }
        if (countActiveBatches() >= MAX_BATCHES) {
            return "报废提醒最多 40 条，请先处理已到期的";
        }
        long now = System.currentTimeMillis();
        BatchItem item = newBatchItem(this, name.trim(), minutes, now);
        item.brewMinutes = Math.max(0, Math.min(1440, brewMinutes));
        item.teaId = teaId == null ? "" : teaId;
        batches.add(item);
        afterLocalChange();
        return null;
    }

    private String addCustomBatchLocal(String name, long expireAt) {
        if (!AppConfig.batchEnabled(this)) {
            return "请先在设置里启用报废提醒";
        }
        if (name == null || name.trim().isEmpty()) {
            return "请输入名称";
        }
        if (name.trim().length() > 10) {
            return "名称最多 10 个字";
        }
        if (countActiveBatches() >= MAX_BATCHES) {
            return "报废提醒最多 40 条，请先处理已到期的";
        }
        long now = System.currentTimeMillis();
        if (expireAt <= now) {
            return "到期时间必须晚于现在";
        }
        if (expireAt > now + 24L * 60L * 60L * 1000L) {
            return "到期时间不能超过 24 小时";
        }
        BatchItem item = newBatchItem(this, name.trim(), 1, now);
        item.expireAt = expireAt;
        item.warnAt = Math.max(now, expireAt - AppConfig.leadMinutes(this) * 60000L);
        batches.add(item);
        afterLocalChange();
        return null;
    }

    private static BatchItem newBatchItem(Context context, String name, int minutes, long now) {
        BatchItem item = new BatchItem();
        item.id = UUID.randomUUID().toString();
        item.name = name;
        item.startAt = now;
        item.expireAt = now + minutes * 60000L;
        item.warnAt = Math.max(now, item.expireAt - AppConfig.leadMinutes(context) * 60000L);
        item.rev = AppConfig.nextRevision(context);
        item.origin = AppConfig.deviceId(context);
        item.deleted = false;
        item.updatedAt = now;
        item.ackWarn = false;
        item.warnAckAt = 0L;
        item.popupAckAt = 0L;
        item.brewMinutes = 0;
        item.teaId = "";
        return item;
    }

    private void deleteTimerLocal(TimerItem item) {
        if (item == null || item.deleted) {
            return;
        }
        item.deleted = true;
        item.rev = AppConfig.nextRevision(this);
        item.origin = AppConfig.deviceId(this);
        item.updatedAt = System.currentTimeMillis();
        cancelPromptPlayback();
        afterLocalChange();
    }

    private void deleteBatchLocal(BatchItem item) {
        if (item == null || item.deleted) {
            return;
        }
        long now = System.currentTimeMillis();
        item.deleted = true;
        item.rev = AppConfig.nextRevision(this);
        item.origin = AppConfig.deviceId(this);
        item.updatedAt = now;
        deleteLinkedTimers(item.id, now);
        cancelPromptPlayback();
        afterLocalChange();
    }

    private void startTeaKeep(TeaType tea) {
        if (tea == null) {
            return;
        }
        String error = addBatchLocal(tea.name, tea.keepMinutes, tea.brewMinutes, tea.id);
        if (error == null) {
            Toast.makeText(this,
                    "已生成报废倒计时：" + tea.name + "，" + formatShortMinutes(tea.keepMinutes)
                            + "后到期；再点任务里的这条可开始预制",
                    Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------------
    // Ball and touch handling
    // ------------------------------------------------------------------

    private int dp(float value) {
        return UiKit.dp(this, value);
    }

    private int ballSizePx() {
        return Math.max(dp(30), Math.round(dp(56 * AppConfig.ballScale(this) / 100f)));
    }

    private boolean createBall() {
        if (ballView != null) {
            return true;
        }
        ImageView view = new ImageView(this);
        view.setImageResource(R.mipmap.ic_launcher);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setClipToOutline(true);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        view.setContentDescription("It's Ok Tea 悬浮球");
        view.setAlpha(AppConfig.ballAlphaPercent(this) / 100f);
        int size = ballSizePx();
        ballView = view;
        ballLp = UiKit.overlayParams(this, size, size);
        int defaultX = screenW - size - dp(6);
        int defaultY = screenH / 2 - size / 2;
        ballLp.x = UiKit.clamp(positionPrefs.getInt("ball_x", defaultX), 0, Math.max(0, screenW - size));
        ballLp.y = UiKit.clamp(positionPrefs.getInt("ball_y", defaultY), 0, Math.max(0, screenH - size));
        installBallTouch(view);
        try {
            windowManager.addView(view, ballLp);
        } catch (Throwable t) {
            Log.e(TAG, "cannot add ball", t);
            ballView = null;
            ballLp = null;
            Toast.makeText(this, "无法显示悬浮球，请回到 It's Ok Tea 检查悬浮窗权限", Toast.LENGTH_LONG).show();
            stopSelf();
            return false;
        }
        return true;
    }

    private void updateBallAppearance() {
        if (ballView == null || ballLp == null) {
            return;
        }
        int size = ballSizePx();
        if (ballLp.width != size) {
            int centerX = ballLp.x + ballLp.width / 2;
            int centerY = ballLp.y + ballLp.height / 2;
            ballLp.width = size;
            ballLp.height = size;
            ballLp.x = UiKit.clamp(centerX - size / 2, 0, Math.max(0, screenW - size));
            ballLp.y = UiKit.clamp(centerY - size / 2, 0, Math.max(0, screenH - size));
            saveBallPosition();
        }
        ballView.setAlpha(AppConfig.ballAlphaPercent(this) / 100f);
        try {
            windowManager.updateViewLayout(ballView, ballLp);
        } catch (Throwable ignored) {
        }
        positionBigTimers();
    }

    private void saveBallPosition() {
        if (ballLp == null) {
            return;
        }
        positionPrefs.edit().putInt("ball_x", ballLp.x).putInt("ball_y", ballLp.y).apply();
    }

    private void installBallTouch(final View view) {
        view.setOnTouchListener(new View.OnTouchListener() {
            float downRawX;
            float downRawY;
            int startX;
            int startY;
            boolean dragging;
            boolean secondTap;
            boolean longPressFired;
            boolean singleTapPending;

            final Runnable longPressRunnable = new Runnable() {
                @Override
                public void run() {
                    if (destroyed || dragging || longPressFired) {
                        return;
                    }
                    longPressFired = true;
                    Toast.makeText(TimerService.this, "已退出悬浮球", Toast.LENGTH_SHORT).show();
                    stopSelf();
                }
            };

            final Runnable singleTapRunnable = new Runnable() {
                @Override
                public void run() {
                    singleTapPending = false;
                    if (destroyed) {
                        return;
                    }
                    toggleMenu();
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        startX = ballLp.x;
                        startY = ballLp.y;
                        dragging = false;
                        longPressFired = false;
                        secondTap = singleTapPending;
                        singleTapPending = false;
                        mainHandler.removeCallbacks(singleTapRunnable);
                        mainHandler.removeCallbacks(longPressRunnable);
                        mainHandler.postDelayed(longPressRunnable, BALL_LONG_PRESS_MS);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        if (!dragging && (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4))) {
                            dragging = true;
                            secondTap = false;
                            mainHandler.removeCallbacks(longPressRunnable);
                            hideTransientPanels();
                        }
                        if (dragging) {
                            ballLp.x = UiKit.clamp(startX + (int) dx, 0, Math.max(0, screenW - ballLp.width));
                            ballLp.y = UiKit.clamp(startY + (int) dy, 0, Math.max(0, screenH - ballLp.height));
                            try {
                                windowManager.updateViewLayout(ballView, ballLp);
                            } catch (Throwable ignored) {
                            }
                            positionBigTimers();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        mainHandler.removeCallbacks(longPressRunnable);
                        if (dragging) {
                            saveBallPosition();
                        } else if (!longPressFired) {
                            if (secondTap) {
                                if (AppConfig.ballHideEnabled(TimerService.this)) {
                                    hideBallTemporarily();
                                } else {
                                    toggleMenu();
                                }
                            } else {
                                singleTapPending = true;
                                mainHandler.postDelayed(singleTapRunnable, BALL_DOUBLE_TAP_MS);
                            }
                        }
                        secondTap = false;
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        mainHandler.removeCallbacks(longPressRunnable);
                        if (dragging) {
                            saveBallPosition();
                        }
                        secondTap = false;
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // Menu
    // ------------------------------------------------------------------

    private void toggleMenu() {
        if (isAttached(menuView)) {
            hideMenu();
            return;
        }
        hideTeaPanel();
        hideKeypad();
        showMenu();
    }

    private void showMenu() {
        if (ballView == null || ballLp == null) {
            return;
        }
        hideMenu();
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.round(this, UiKit.color(this, R.color.white), 12f,
                UiKit.color(this, R.color.card_stroke)));
        root.setPadding(dp(7), dp(7), dp(7), dp(7));
        int width = dp(120);

        if (AppConfig.showTea(this)) {
            root.addView(menuItem("预制", new Runnable() {
                @Override
                public void run() {
                    hideMenu();
                    showTeaPanel();
                }
            }));
            for (final TeaType tea : TeaStore.load(this)) {
                if (!tea.showInMenu) {
                    continue;
                }
                root.addView(menuItem(tea.name, new Runnable() {
                    @Override
                    public void run() {
                        hideMenu();
                        startTeaKeep(tea);
                    }
                }));
            }
        }
        if (AppConfig.showCustom(this)) {
            root.addView(menuItem("自定义", new Runnable() {
                @Override
                public void run() {
                    hideMenu();
                    showKeypad();
                }
            }));
        }
        if (AppConfig.showBatch(this)) {
            root.addView(menuItem("管理提醒", new Runnable() {
                @Override
                public void run() {
                    hideMenu();
                    taskCollapsed = false;
                    AppConfig.setTaskPanelOpened(TimerService.this, true);
                    renderTaskPanel();
                }
            }));
        }

        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = root.getMeasuredHeight();
        menuLp = UiKit.overlayParams(this, width, height);
        int gap = dp(8);
        if (ballLp.x + ballLp.width / 2 > screenW / 2) {
            menuLp.x = ballLp.x - width - gap;
        } else {
            menuLp.x = ballLp.x + ballLp.width + gap;
        }
        menuLp.x = UiKit.clamp(menuLp.x, dp(4), Math.max(dp(4), screenW - width - dp(4)));
        menuLp.y = UiKit.clamp(ballLp.y + ballLp.height / 2 - height / 2, dp(4),
                Math.max(dp(4), screenH - height - dp(4)));
        menuLp.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        root.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                    hideMenu();
                    return true;
                }
                return false;
            }
        });
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMenu();
            }
        });
        if (addOverlay(root, menuLp)) {
            menuView = root;
        }
    }

    private TextView menuItem(String label, final Runnable action) {
        TextView view = UiKit.clickableText(this, label, 15f, UiKit.color(this, R.color.primary),
                8f, 10f, 8f, UiKit.color(this, R.color.button_soft), 0);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(4);
        view.setLayoutParams(lp);
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        return view;
    }

    private void hideMenu() {
        removeWindow(menuView);
        menuView = null;
        menuLp = null;
    }

    // ------------------------------------------------------------------
    // Tea picker panel
    // ------------------------------------------------------------------

    private void showTeaPanel() {
        hideMenu();
        hideKeypad();
        hideTeaPanel();
        final List<TeaType> teas = TeaStore.load(this);
        int width = Math.min(dp(350), Math.max(dp(260), screenW - dp(16)));
        int inner = width - dp(24);
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.round(this, UiKit.color(this, R.color.white), 14f,
                UiKit.color(this, R.color.card_stroke)));
        root.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = UiKit.text(this, "开始预制物料", 18f, UiKit.color(this, R.color.primary));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = UiKit.clickableText(this, "关闭", 12f, UiKit.color(this, R.color.muted),
                9f, 5f, 7f, UiKit.color(this, R.color.button_soft), 0);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideTeaPanel();
            }
        });
        header.addView(close);
        root.addView(header);

        TextView hint = UiKit.text(this, "点一下物料 → 先生成报废倒计时；再点任务面板里的这条 → 才开始预制倒计时。", 11.5f,
                UiKit.color(this, R.color.muted));
        hint.setPadding(0, dp(4), 0, dp(7));
        root.addView(hint);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        if (teas.isEmpty()) {
            TextView empty = UiKit.text(this, "还没有物料。请打开「It's Ok Tea」App，在「物料设置」里添加。", 13f,
                    UiKit.color(this, R.color.muted));
            empty.setPadding(dp(4), dp(16), dp(4), dp(16));
            content.addView(empty);
        } else {
            for (TeaType tea : teas) {
                content.addView(buildTeaRow(tea));
            }
        }
        int listHeight = Math.min(Math.max(dp(80), measureHeight(content, inner)),
                Math.min(dp(360), screenH / 2));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, listHeight));

        TextView footer = UiKit.text(this, "要增删或修改物料，请到 App 的「物料设置」。", 11f,
                UiKit.color(this, R.color.muted));
        footer.setPadding(0, dp(7), 0, 0);
        root.addView(footer);

        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = root.getMeasuredHeight();
        teaLp = UiKit.overlayParams(this, width, height);
        teaLp.x = (screenW - width) / 2;
        teaLp.y = Math.max(dp(12), (screenH - height) / 2);
        if (addOverlay(root, teaLp)) {
            teaView = root;
        }
    }

    private View buildTeaRow(final TeaType tea) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(UiKit.round(this, UiKit.color(this, R.color.background), 10f,
                UiKit.color(this, R.color.card_stroke)));
        box.setPadding(dp(10), dp(9), dp(10), dp(9));
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        boxLp.bottomMargin = dp(8);
        box.setLayoutParams(boxLp);
        box.setClickable(true);
        box.setFocusable(true);

        TextView name = UiKit.text(this, tea.name, 15.5f, UiKit.color(this, R.color.ink));
        name.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(name);
        String brewText = tea.brewMinutes == 0
                ? "不需要预制" : "预制 " + formatShortMinutes(tea.brewMinutes);
        TextView summary = UiKit.text(this,
                "倒计时提醒 " + formatShortMinutes(tea.keepMinutes) + " · " + brewText,
                12f, UiKit.color(this, R.color.muted));
        summary.setPadding(0, dp(2), 0, 0);
        box.addView(summary);
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                TeaType fresh = TeaStore.find(TimerService.this, tea.id);
                if (fresh == null) {
                    Toast.makeText(TimerService.this, "这个物料已被删除", Toast.LENGTH_SHORT).show();
                    hideTeaPanel();
                    return;
                }
                startTeaKeep(fresh);
                hideTeaPanel();
            }
        });
        return box;
    }

    private void hideTeaPanel() {
        removeWindow(teaView);
        teaView = null;
        teaLp = null;
    }

    // ------------------------------------------------------------------
    // Custom minute keypad
    // ------------------------------------------------------------------

    private void showKeypad() {
        hideMenu();
        hideTeaPanel();
        hideKeypad();
        keypadInput.setLength(0);
        final int width = Math.min(dp(300), Math.max(dp(250), screenW - dp(16)));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.round(this, UiKit.color(this, R.color.white), 14f,
                UiKit.color(this, R.color.card_stroke)));
        root.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = UiKit.text(this, "自定义", 18f, UiKit.color(this, R.color.primary));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        TextView hint = UiKit.text(this, "输入分钟数（1—999）", 11.5f, UiKit.color(this, R.color.muted));
        hint.setPadding(0, dp(3), 0, dp(4));
        root.addView(hint);
        keypadDisplay = UiKit.text(this, "输入分钟数", 27f, UiKit.color(this, R.color.ink));
        keypadDisplay.setTypeface(Typeface.DEFAULT_BOLD);
        keypadDisplay.setGravity(Gravity.CENTER);
        keypadDisplay.setPadding(0, dp(8), 0, dp(8));
        root.addView(keypadDisplay, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"清空", "0", "退格"}
        };
        for (String[] labels : rows) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < labels.length; i++) {
                final String label = labels[i];
                TextView key = UiKit.clickableText(this, label, 17f, UiKit.color(this, R.color.ink),
                        4f, 11f, 8f, UiKit.color(this, R.color.button_soft), 0);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) {
                    lp.leftMargin = dp(4);
                }
                line.addView(key, lp);
                key.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        onKeypadKey(label);
                    }
                });
            }
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lineLp.topMargin = dp(4);
            root.addView(line, lineLp);
        }

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bottomLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bottomLp.topMargin = dp(8);
        root.addView(bottom, bottomLp);
        TextView cancel = UiKit.clickableText(this, "取消", 14f, UiKit.color(this, R.color.primary),
                4f, 11f, 8f, UiKit.color(this, R.color.button_soft), 0);
        LinearLayout.LayoutParams lpCancel = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lpCancel.rightMargin = dp(4);
        bottom.addView(cancel, lpCancel);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideKeypad();
            }
        });
        TextView start = UiKit.clickableText(this, "开始计时", 14f, Color.WHITE,
                4f, 11f, 8f, UiKit.color(this, R.color.primary), 0);
        LinearLayout.LayoutParams lpStart = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lpStart.leftMargin = dp(4);
        bottom.addView(start, lpStart);
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startFromKeypad();
            }
        });

        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = root.getMeasuredHeight();
        keypadLp = UiKit.overlayParams(this, width, height);
        keypadLp.x = (screenW - width) / 2;
        keypadLp.y = Math.max(dp(12), (screenH - height) / 2);
        if (addOverlay(root, keypadLp)) {
            keypadView = root;
        }
        refreshKeypadDisplay();
    }

    private void onKeypadKey(String label) {
        if ("清空".equals(label)) {
            keypadInput.setLength(0);
        } else if ("退格".equals(label)) {
            if (keypadInput.length() > 0) {
                keypadInput.deleteCharAt(keypadInput.length() - 1);
            }
        } else {
            if (keypadInput.length() >= 3) {
                Toast.makeText(this, "最多输入 3 位数字", Toast.LENGTH_SHORT).show();
                return;
            }
            if (keypadInput.length() == 0 && "0".equals(label)) {
                return;
            }
            keypadInput.append(label);
        }
        refreshKeypadDisplay();
    }

    private void refreshKeypadDisplay() {
        if (keypadDisplay == null) {
            return;
        }
        keypadDisplay.setText(keypadInput.length() == 0 ? "输入分钟数" : keypadInput + " 分钟");
    }

    private void startFromKeypad() {
        int minutes;
        try {
            minutes = Integer.parseInt(keypadInput.toString());
        } catch (Exception e) {
            Toast.makeText(this, "请先输入分钟数", Toast.LENGTH_SHORT).show();
            return;
        }
        if (minutes < 1 || minutes > 999) {
            Toast.makeText(this, "请输入 1—999 分钟", Toast.LENGTH_SHORT).show();
            return;
        }
        if (addTimerLocal("自定义 " + minutes + " 分钟", minutes * 60000L, TimerItem.KIND_CUSTOM)) {
            hideKeypad();
            Toast.makeText(this, "已开始 " + minutes + " 分钟计时", Toast.LENGTH_SHORT).show();
        }
    }

    private void hideKeypad() {
        removeWindow(keypadView);
        keypadView = null;
        keypadLp = null;
        keypadDisplay = null;
        keypadInput.setLength(0);
    }

    // ------------------------------------------------------------------
    // Task panel (countdowns + expiry reminders together)
    // ------------------------------------------------------------------

    /**
     * The large reminder countdowns are overlays anchored to the floating
     * ball. Text sizes keep the name/expiry pair at half the countdown size;
     * colors and wording follow the warning/expired states. Each card has its
     * own × button using the same delete-confirmation flow as the task panel.
     */
    private void renderBigTimers() {
        if (temporarilyHidden) {
            return;
        }
        bigTimerRefs.clear();

        if (ballLp == null) {
            removeWindow(bigTimersView);
            bigTimersView = null;
            bigTimersLp = null;
            return;
        }
        List<TimerItem> activeTimerItems = new ArrayList<>();
        for (TimerItem item : timers) {
            if (!item.deleted && (TimerItem.KIND_BREW.equals(item.kind)
                    || TimerItem.KIND_CUSTOM.equals(item.kind))) {
                activeTimerItems.add(item);
            }
        }
        List<BatchItem> active = new ArrayList<>();
        if (AppConfig.batchEnabled(this)) {
            for (BatchItem item : batches) {
                if (!item.deleted) {
                    active.add(item);
                }
            }
        }
        if (active.isEmpty() && activeTimerItems.isEmpty()) {
            removeWindow(bigTimersView);
            bigTimersView = null;
            bigTimersLp = null;
            return;
        }
        Collections.sort(activeTimerItems, new Comparator<TimerItem>() {
            @Override
            public int compare(TimerItem a, TimerItem b) {
                return Long.compare(a.endAt, b.endAt);
            }
        });
        Collections.sort(active, new Comparator<BatchItem>() {
            @Override
            public int compare(BatchItem a, BatchItem b) {
                return Long.compare(a.expireAt, b.expireAt);
            }
        });

        float scale = AppConfig.bigTimerScalePercent(this) / 100f * BIG_TIMER_BASE_FACTOR;
        float smallSize = 13f * scale;
        float countdownSize = smallSize * 2f;
        int width = Math.min(dp(208f * scale), Math.max(dp(120), screenW - dp(16)));
        boolean reuse = bigTimersView != null && bigTimersLp != null;
        LinearLayout root = reuse ? bigTimersView : new LinearLayout(this);
        if (reuse) {
            root.removeAllViews();
        }
        root.setOrientation(LinearLayout.VERTICAL);
        long now = System.currentTimeMillis();
        for (TimerItem timer : activeTimerItems) {
            int closeSize = Math.max(dp(40), Math.round(dp(44f * scale)));
            FrameLayout card = new FrameLayout(this);
            card.setMinimumHeight(dp(58f * scale));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(3);
            card.setLayoutParams(cardLp);

            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(10f * scale), dp(3f * scale),
                    closeSize + dp(2f * scale), dp(3f * scale));
            TextView label = UiKit.text(this, "", smallSize, Color.WHITE);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            TextView countdown = UiKit.text(this, "", countdownSize, Color.WHITE);
            countdown.setTypeface(Typeface.DEFAULT_BOLD);
            countdown.setIncludeFontPadding(false);
            body.addView(countdown);
            card.addView(body, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
            final String timerId = timer.id;
            TextView close = UiKit.text(this, "×",
                    22f * scale, Color.WHITE);
            close.setTypeface(Typeface.DEFAULT_BOLD);
            close.setGravity(Gravity.CENTER);
            close.setPadding(0, 0, 0, 0);
            String timerKindLabel = TimerItem.KIND_BREW.equals(timer.kind)
                    ? "预制计时" : "自定义计时";
            close.setContentDescription("删除" + timerKindLabel + timerTitle(timer));
            close.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    TimerItem fresh = findTimer(timerId);
                    if (fresh != null && !fresh.deleted) {
                        deleteTimerLocal(fresh);
                    }
                }
            });
            FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
                    closeSize, closeSize, Gravity.END | Gravity.CENTER_VERTICAL);
            card.addView(close, closeLp);
            card.setContentDescription(timerKindLabel + timerTitle(timer));
            root.addView(card);
            BigTimerRef ref = new BigTimerRef(timer.id, true, label, countdown, card);
            bigTimerRefs.add(ref);
            styleBigBrewTimer(ref, timer, now);
        }
        for (BatchItem item : active) {
            int closeSize = Math.max(dp(40), Math.round(dp(44f * scale)));
            FrameLayout card = new FrameLayout(this);
            card.setMinimumHeight(dp(58f * scale));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(3);
            card.setLayoutParams(cardLp);

            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(10f * scale), dp(3f * scale),
                    closeSize + dp(2f * scale), dp(3f * scale));
            TextView label = UiKit.text(this, "", smallSize, Color.WHITE);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            TextView countdown = UiKit.text(this, "", countdownSize, Color.WHITE);
            countdown.setTypeface(Typeface.DEFAULT_BOLD);
            countdown.setIncludeFontPadding(false);
            countdown.setSingleLine(true);
            LinearLayout countdownRow = new LinearLayout(this);
            countdownRow.setOrientation(LinearLayout.HORIZONTAL);
            countdownRow.setGravity(Gravity.CENTER_VERTICAL);
            countdownRow.addView(countdown);
            if (!hasBrewHistoryForBatch(item.id)) {
                TextView pending = UiKit.text(this, "待预制", smallSize, Color.WHITE);
                pending.setTypeface(Typeface.DEFAULT_BOLD);
                pending.setAlpha(0.78f);
                pending.setSingleLine(true);
                LinearLayout.LayoutParams pendingLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                pendingLp.leftMargin = dp(5f * scale);
                countdownRow.addView(pending, pendingLp);
            }
            body.addView(countdownRow, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            card.addView(body, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

            final String batchId = item.id;
            TextView close = UiKit.text(this, "×",
                    22f * scale, Color.WHITE);
            close.setTypeface(Typeface.DEFAULT_BOLD);
            close.setGravity(Gravity.CENTER);
            close.setPadding(0, 0, 0, 0);
            close.setContentDescription("删除" + batchDisplayName(item) + "报废提醒");
            close.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    BatchItem fresh = findBatch(batchId);
                    if (fresh != null && !fresh.deleted) {
                        confirmDeleteBatch(fresh);
                    }
                }
            });
            FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
                    closeSize, closeSize, Gravity.END | Gravity.CENTER_VERTICAL);
            card.addView(close, closeLp);
            card.setFocusable(true);
            card.setContentDescription("点击开始" + batchDisplayName(item) + "预制");
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startBrewFromBigCard(batchId);
                }
            });

            root.addView(card);
            BigTimerRef ref = new BigTimerRef(item.id, false, label, countdown, card);
            bigTimerRefs.add(ref);
            styleBigTimer(ref, item, now);
        }

        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = root.getMeasuredHeight();
        if (reuse) {
            bigTimersLp.width = width;
            bigTimersLp.height = height;
            positionBigTimers();
        } else {
            WindowManager.LayoutParams lp = UiKit.overlayParams(this, width, height);
            bigTimersLp = lp;
            positionBigTimers();
            if (addOverlay(root, lp)) {
                bigTimersView = root;
            } else {
                bigTimersLp = null;
                bigTimerRefs.clear();
            }
        }
        syncBigTimerClickThrough();
    }

    private void styleBigTimer(BigTimerRef ref, BatchItem item, long now) {
        boolean expired = now >= item.expireAt;
        boolean warning = !expired && now >= item.warnAt;
        ref.label.setText(batchDisplayName(item) + " · " + formatBigTimerDeadline(item.expireAt) + "到期");
        ref.countdown.setText(expired ? "已过期" : formatRemaining(item.expireAt - now));
        int state = expired ? 2 : (warning ? 1 : 0);
        if (state != ref.styleState) {
            ref.styleState = state;
            int bg = expired ? BIG_EXPIRED_BG
                    : (warning ? BIG_WARNING_BG : AppConfig.bigTimerBackgroundColor(this));
            bg = applyAlpha(bg, AppConfig.bigTimerAlphaPercent(this));
            ref.card.setBackground(UiKit.round(this, bg, 14f, 0x44FFFFFF));
            ref.countdown.setTextColor(expired ? Color.WHITE
                    : (warning ? BIG_WARNING_TIME : AppConfig.bigTimerFontColor(this)));
        }
    }

    private void styleBigBrewTimer(BigTimerRef ref, TimerItem item, long now) {
        boolean ended = now >= item.endAt;
        ref.label.setText(timerTitle(item) + " · " + formatBigTimerDeadline(item.endAt) + "到点");
        ref.countdown.setText(ended
                ? "已过 " + formatRemaining(now - item.endAt)
                : formatRemaining(item.endAt - now));
        int state = ended ? 2 : 0;
        if (state != ref.styleState) {
            ref.styleState = state;
            int bg = ended ? BIG_BREW_DONE_BG : AppConfig.bigTimerBackgroundColor(this);
            bg = applyAlpha(bg, AppConfig.bigTimerAlphaPercent(this));
            ref.card.setBackground(UiKit.round(this, bg, 14f, 0x44FFFFFF));
            ref.countdown.setTextColor(ended ? Color.WHITE : AppConfig.bigTimerFontColor(this));
        }
    }

    private int applyAlpha(int color, int percent) {
        int alpha = Math.round(255 * Math.max(0, Math.min(100, percent)) / 100f);
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private void updateBigTimers(long now) {
        for (BigTimerRef ref : bigTimerRefs) {
            if (ref.timer) {
                TimerItem item = findTimer(ref.id);
                if (item != null && !item.deleted) {
                    styleBigBrewTimer(ref, item, now);
                }
            } else {
                BatchItem item = findBatch(ref.id);
                if (item != null && !item.deleted) {
                    styleBigTimer(ref, item, now);
                }
            }
        }
    }

    private void positionBigTimers() {
        if (bigTimersLp == null || ballLp == null) {
            return;
        }
        int gap = dp(8);
        if (ballLp.x + ballLp.width / 2 > screenW / 2) {
            bigTimersLp.x = ballLp.x - bigTimersLp.width - gap;
        } else {
            bigTimersLp.x = ballLp.x + ballLp.width + gap;
        }
        bigTimersLp.x = UiKit.clamp(bigTimersLp.x, 0, Math.max(0, screenW - bigTimersLp.width));
        bigTimersLp.y = UiKit.clamp(ballLp.y + ballLp.height / 2 - bigTimersLp.height / 2,
                dp(4), Math.max(dp(4), screenH - bigTimersLp.height - dp(4)));
        if (bigTimersView != null) {
            try {
                windowManager.updateViewLayout(bigTimersView, bigTimersLp);
            } catch (Throwable ignored) {
            }
        }
    }

    private void renderTaskPanel() {
        if (temporarilyHidden) {
            return;
        }
        rows.clear();
        renderBigTimers();
        refreshPopupWindows(System.currentTimeMillis());

        List<TimerItem> activeTimers = new ArrayList<>();
        for (TimerItem item : timers) {
            if (!item.deleted) {
                activeTimers.add(item);
            }
        }
        List<BatchItem> activeBatches = new ArrayList<>();
        if (AppConfig.batchEnabled(this)) {
            for (BatchItem item : batches) {
                if (!item.deleted) {
                    activeBatches.add(item);
                }
            }
        }
        if (taskCollapsed) {
            removeWindow(taskView);
            taskView = null;
            return;
        }
        Collections.sort(activeTimers, new Comparator<TimerItem>() {
            @Override
            public int compare(TimerItem a, TimerItem b) {
                return Long.compare(a.endAt, b.endAt);
            }
        });
        Collections.sort(activeBatches, new Comparator<BatchItem>() {
            @Override
            public int compare(BatchItem a, BatchItem b) {
                return Long.compare(a.expireAt, b.expireAt);
            }
        });

        float scale = AppConfig.cardScale(this) / 100f;
        int width = Math.min(dp(310), screenW - dp(16));
        int padding = Math.max(dp(8), Math.round(dp(11)));
        long now = System.currentTimeMillis();

        boolean reuse = taskView != null;
        LinearLayout root = reuse ? taskView : new LinearLayout(this);
        if (reuse) {
            root.removeAllViews();
        }
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.round(this, UiKit.color(this, R.color.white), 13f,
                UiKit.color(this, R.color.card_stroke)));
        root.setPadding(padding, dp(9), padding, dp(9));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        final TextView drag = UiKit.text(this, "≡", 18f, UiKit.color(this, R.color.muted));
        drag.setPadding(dp(5), dp(1), dp(7), dp(1));
        drag.setContentDescription("拖动面板");
        header.addView(drag);
        TextView heading = UiKit.text(this, "管理提醒", 16f * scale, UiKit.color(this, R.color.primary));
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(heading, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView count = UiKit.text(this, String.valueOf(activeTimers.size() + activeBatches.size()), 12f,
                UiKit.color(this, R.color.muted));
        count.setPadding(dp(4), 0, dp(7), 0);
        header.addView(count);
        TextView collapse = UiKit.clickableText(this, "收起", 11.5f, UiKit.color(this, R.color.muted),
                8f, 4f, 7f, UiKit.color(this, R.color.button_soft), 0);
        collapse.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resetCustomBatchFormState();
                taskCollapsed = true;
                AppConfig.setTaskPanelOpened(TimerService.this, false);
                renderTaskPanel();
            }
        });
        header.addView(collapse);
        root.addView(header);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(6), 0, 0);
        if (activeTimers.isEmpty() && activeBatches.isEmpty()) {
            TextView empty = UiKit.text(this,
                    "当前没有计时或提醒，可点下方「自定义报废提醒」添加。",
                    12f * scale, UiKit.color(this, R.color.muted));
            empty.setPadding(0, dp(8), 0, dp(8));
            content.addView(empty);
        }
        if (!activeTimers.isEmpty()) {
            content.addView(sectionTitle("计时中", scale));
            for (TimerItem item : activeTimers) {
                content.addView(buildTimerRow(item, now, scale));
            }
        }
        if (!activeBatches.isEmpty()) {
            content.addView(sectionTitle("报废提醒", scale));
            for (BatchItem item : activeBatches) {
                content.addView(buildBatchRow(item, now, scale));
            }
        }

        int inner = width - padding * 2;
        int listHeight = Math.min(Math.max(dp(40), measureHeight(content, inner)),
                Math.min(dp(420), Math.max(dp(180), (int) (screenH * 0.56f))));
        if (customBatchFormVisible) {
            listHeight = Math.min(listHeight, Math.max(dp(72), (int) (screenH * 0.28f)));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, listHeight));

        TextView footer = UiKit.text(this, "点按钮确认；操作会同步到同一局域网里的其他设备", 10.5f,
                UiKit.color(this, R.color.muted));
        footer.setPadding(0, dp(4), 0, 0);
        root.addView(footer);

        if (customBatchFormVisible) {
            addCustomBatchInlineForm(root, scale);
        } else {
            customBatchNameField = null;
            customBatchTimeField = null;
            TextView addCustom = UiKit.clickableText(this, "自定义报废提醒", 13f * scale,
                    UiKit.color(this, R.color.primary), 10f, 7f, 8f,
                    UiKit.color(this, R.color.button_soft), 0);
            addCustom.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams addCustomLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            addCustomLp.topMargin = dp(4);
            addCustomLp.bottomMargin = dp(2);
            addCustom.setLayoutParams(addCustomLp);
            addCustom.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openCustomBatchForm();
                }
            });
            root.addView(addCustom);
        }

        if (taskLp == null) {
            taskLp = UiKit.overlayParams(this, width, WindowManager.LayoutParams.WRAP_CONTENT);
            taskLp.x = UiKit.clamp(positionPrefs.getInt("task_x", dp(8)), 0, Math.max(0, screenW - width));
            taskLp.y = UiKit.clamp(positionPrefs.getInt("task_y", dp(86)), 0, Math.max(0, screenH - dp(80)));
        }
        taskLp.width = width;
        taskLp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        taskLp.x = UiKit.clamp(taskLp.x, 0, Math.max(0, screenW - width));
        taskLp.y = UiKit.clamp(taskLp.y, 0, Math.max(0, screenH - dp(80)));
        if (customBatchFormVisible) {
            taskLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            taskLp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        } else {
            taskLp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            taskLp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED;
        }
        if (AppConfig.taskPanelPinned(this)) {
            taskLp.flags &= ~WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        } else {
            taskLp.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        }
        attachTaskDrag(drag);
        attachTaskDrag(root);
        if (reuse) {
            try {
                windowManager.updateViewLayout(root, taskLp);
            } catch (Throwable ignored) {
            }
        } else if (addOverlay(root, taskLp)) {
            taskView = root;
        }
    }

    private TextView sectionTitle(String text, float scale) {
        TextView view = UiKit.text(this, text, 12f * scale, UiKit.color(this, R.color.muted));
        view.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(5);
        lp.bottomMargin = dp(4);
        view.setLayoutParams(lp);
        return view;
    }

    private View buildTimerRow(final TimerItem item, long now, float scale) {
        boolean ended = now >= item.endAt;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int padV = Math.max(dp(6), Math.round(dp(8) * scale));
        row.setPadding(dp(9), padV, dp(9), padV);
        row.setBackground(UiKit.round(this,
                UiKit.color(this, ended ? R.color.button_soft : R.color.background),
                9f, UiKit.color(this, R.color.card_stroke)));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(5);
        row.setLayoutParams(rowLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView title = UiKit.text(this, timerTitle(item), 14f * scale, UiKit.color(this, R.color.ink));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setMaxLines(2);
        texts.addView(title);
        TextView detail = UiKit.text(this, timerDetail(item, now), 12f * scale,
                UiKit.color(this, R.color.muted));
        detail.setPadding(0, dp(2), 0, 0);
        texts.addView(detail);

        String actionLabel = ended
                ? (TimerItem.KIND_BREW.equals(item.kind) ? "已处理" : "知道了")
                : "取消";
        TextView action = UiKit.clickableText(this, actionLabel,
                12.5f * scale, ended ? Color.WHITE : UiKit.color(this, R.color.primary),
                8f, 6f, 7f,
                ended ? UiKit.color(this, R.color.primary) : UiKit.color(this, R.color.button_soft), 0);
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionLp.leftMargin = dp(6);
        row.addView(action, actionLp);
        action.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                TimerItem fresh = findTimer(item.id);
                deleteTimerLocal(fresh);
            }
        });
        rows.add(new RowRef(false, item.id, title, detail));
        return row;
    }

    private View buildBatchRow(final BatchItem item, long now, float scale) {
        boolean expired = item.isExpired(now);
        boolean warning = !expired && now >= item.warnAt;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int padV = Math.max(dp(6), Math.round(dp(8) * scale));
        row.setPadding(dp(9), padV, dp(9), padV);
        int bg = expired ? 0xFFF6DDD8 : warning ? 0xFFFFEFD6
                : UiKit.color(this, R.color.background);
        row.setBackground(UiKit.round(this, bg, 9f, UiKit.color(this, R.color.card_stroke)));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(5);
        row.setLayoutParams(rowLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout titleLine = new LinearLayout(this);
        titleLine.setOrientation(LinearLayout.HORIZONTAL);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = UiKit.text(this, batchDisplayName(item), 14f * scale,
                UiKit.color(this, R.color.ink));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setMaxLines(2);
        titleLine.addView(title);
        int brewMinutes = brewMinutesForBatch(item);
        if (!expired && brewMinutes > 0 && !hasBrewHistoryForBatch(item.id)) {
            TextView brewHint = UiKit.text(this, "点此开始预制",
                    11.5f * scale, UiKit.color(this, R.color.primary));
            brewHint.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hintLp.leftMargin = dp(8);
            titleLine.addView(brewHint, hintLp);
        }
        texts.addView(titleLine);
        TextView detail = UiKit.text(this, batchDetail(item, now), 12f * scale,
                UiKit.color(this, R.color.muted));
        detail.setPadding(0, dp(2), 0, 0);
        texts.addView(detail);
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startBrewFromBatch(findBatch(item.id));
            }
        });

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        TextView calibrate = UiKit.text(this, "校准", 12.5f * scale,
                UiKit.color(this, R.color.primary));
        calibrate.setGravity(Gravity.CENTER);
        calibrate.setPadding(dp(4), dp(6), dp(2), dp(6));
        calibrate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BatchItem fresh = findBatch(item.id);
                if (fresh != null && !fresh.deleted) {
                    showCalibrateBatchDialog(fresh);
                }
            }
        });
        actions.addView(calibrate);

        if (warning) {
            TextView acknowledge = UiKit.clickableText(this, "知道了", 12.5f * scale,
                    UiKit.color(this, R.color.primary), 8f, 6f, 7f,
                    UiKit.color(this, R.color.button_soft), UiKit.color(this, R.color.button_stroke));
            acknowledge.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    BatchItem fresh = findBatch(item.id);
                    if (fresh != null && !fresh.deleted) {
                        ackBatchWarning(fresh);
                    }
                }
            });
            LinearLayout.LayoutParams ackLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ackLp.leftMargin = dp(6);
            actions.addView(acknowledge, ackLp);
        }

        final String mainLabel = expired ? "已处理" : "删除";
        TextView main = UiKit.clickableText(this, mainLabel, 12.5f * scale,
                Color.WHITE, 8f, 6f, 7f,
                UiKit.color(this, R.color.danger), 0);
        LinearLayout.LayoutParams mainLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mainLp.leftMargin = dp(6);
        actions.addView(main, mainLp);
        main.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BatchItem fresh = findBatch(item.id);
                if (fresh == null || fresh.deleted) {
                    return;
                }
                long currentNow = System.currentTimeMillis();
                if (!fresh.isExpired(currentNow) && currentNow < fresh.warnAt) {
                    confirmDeleteBatch(fresh);
                } else {
                    deleteBatchLocal(fresh);
                }
            }
        });
        row.addView(actions);
        rows.add(new RowRef(true, item.id, title, detail));
        return row;
    }

    private void ackBatchWarning(BatchItem item) {
        if (item == null || item.deleted) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now < item.warnAt || now >= item.expireAt) {
            return;
        }
        item.ackWarn = true;
        item.warnAckAt = now;
        item.rev = AppConfig.nextRevision(this);
        item.origin = AppConfig.deviceId(this);
        item.updatedAt = now;
        cancelPromptPlayback();
        afterLocalChange();
        Toast.makeText(this, "已静音临期提醒，倒计时继续", Toast.LENGTH_SHORT).show();
    }

    private void confirmDeleteBatch(final BatchItem item) {
        if (item == null || item.deleted) {
            return;
        }
        long now = System.currentTimeMillis();
        String remaining = now >= item.expireAt
                ? "已过期 " + formatRemaining(now - item.expireAt)
                : formatRemaining(item.expireAt - now);
        String message = "名称：" + batchDisplayName(item)
                + "\n剩余时间：" + remaining
                + "\n到期时间：" + formatDeadline(item.expireAt)
                + "\n\n确定删除这条报废提醒吗？";
        if (hasActiveBrewForBatch(item.id)) {
            message += "\n关联的预制计时也会一并删除。";
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("删除报废提醒")
                .setMessage(message)
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        BatchItem fresh = findBatch(item.id);
                        if (fresh != null && !fresh.deleted) {
                            deleteBatchLocal(fresh);
                        }
                    }
                })
                .create();
        try {
            dialog.getWindow().setType(Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);
        } catch (Throwable ignored) {
        }
        dialog.show();
    }

    private void openCustomBatchForm() {
        customBatchFormVisible = true;
        customBatchNameDraft = "";
        customBatchTimeDraft = "";
        if (taskView != null) {
            removeWindow(taskView);
            taskView = null;
        }
        renderTaskPanel();
        final EditText field = customBatchNameField;
        if (field != null) {
            field.requestFocus();
            field.post(new Runnable() {
                @Override
                public void run() {
                    if (!customBatchFormVisible || customBatchNameField != field) {
                        return;
                    }
                    InputMethodManager imm =
                            (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
                    }
                }
            });
        }
    }

    private void addCustomBatchInlineForm(LinearLayout root, float scale) {
        View form = View.inflate(this, R.layout.dialog_custom_batch, null);
        final EditText nameInput =
                (EditText) form.findViewById(R.id.et_custom_batch_name);
        final EditText timeInput =
                (EditText) form.findViewById(R.id.et_custom_batch_time);
        customBatchNameField = nameInput;
        customBatchTimeField = timeInput;
        nameInput.setText(customBatchNameDraft == null ? "" : customBatchNameDraft);
        timeInput.setText(customBatchTimeDraft == null ? "" : customBatchTimeDraft);
        nameInput.setSelection(nameInput.length());
        timeInput.setSelection(timeInput.length());
        nameInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                customBatchNameDraft = s.toString();
            }
        });
        timeInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                customBatchTimeDraft = s.toString();
            }
        });
        form.findViewById(R.id.btn_custom_batch_cancel).setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeCustomBatchInlineForm();
                    }
                });
        form.findViewById(R.id.btn_custom_batch_add).setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        submitCustomBatchForm();
                    }
                });
        root.addView(form);
    }

    private void submitCustomBatchForm() {
        EditText nameInput = customBatchNameField;
        EditText timeInput = customBatchTimeField;
        if (nameInput == null || timeInput == null) {
            return;
        }
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            nameInput.setError("请输入名称");
            return;
        }
        if (name.length() > 20) {
            nameInput.setError("名称最多 20 个字");
            return;
        }
        String raw = timeInput.getText().toString().trim()
                .replace(":", "")
                .replace("：", "")
                .replace(".", "")
                .replace(" ", "");
        if (raw.length() != 4) {
            timeInput.setError("请输入 24 小时制 4 位数字，例如 1830");
            return;
        }
        int hour;
        int minute;
        try {
            hour = Integer.parseInt(raw.substring(0, 2));
            minute = Integer.parseInt(raw.substring(2, 4));
        } catch (NumberFormatException e) {
            timeInput.setError("请输入 24 小时制 4 位数字，例如 1830");
            return;
        }
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            timeInput.setError("小时 00—23，分钟 00—59");
            return;
        }
        Calendar target = Calendar.getInstance();
        target.set(Calendar.HOUR_OF_DAY, hour);
        target.set(Calendar.MINUTE, minute);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);
        long at = target.getTimeInMillis();
        if (at <= System.currentTimeMillis()) {
            target.add(Calendar.DAY_OF_MONTH, 1);
            at = target.getTimeInMillis();
        }
        resetCustomBatchFormState();
        if (taskView != null) {
            removeWindow(taskView);
            taskView = null;
        }
        String error = addCustomBatchLocal(name, at);
        if (error != null) {
            customBatchFormVisible = true;
            customBatchNameDraft = name;
            customBatchTimeDraft = raw;
            renderTaskPanel();
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this,
                "已添加自定义报废提醒：" + name + "，" + formatDeadline(at) + " 到期",
                Toast.LENGTH_LONG).show();
    }

    private void resetCustomBatchFormState() {
        if (customBatchTimeField != null) {
            hideKeyboardForView(customBatchTimeField);
        } else if (customBatchNameField != null) {
            hideKeyboardForView(customBatchNameField);
        }
        customBatchFormVisible = false;
        customBatchNameDraft = "";
        customBatchTimeDraft = "";
        customBatchNameField = null;
        customBatchTimeField = null;
    }

    private void closeCustomBatchInlineForm() {
        resetCustomBatchFormState();
        if (taskView != null) {
            removeWindow(taskView);
            taskView = null;
        }
        renderTaskPanel();
    }

    private void hideKeyboardForView(View view) {
        if (view == null) {
            return;
        }
        try {
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    private void showCalibrateBatchDialog(final BatchItem item) {
        if (item == null || item.deleted) {
            return;
        }
        Calendar initial = Calendar.getInstance();
        initial.setTimeInMillis(item.expireAt);
        final String batchId = item.id;
        final char[] digits = {
                (char) ('0' + initial.get(Calendar.HOUR_OF_DAY) / 10),
                (char) ('0' + initial.get(Calendar.HOUR_OF_DAY) % 10),
                (char) ('0' + initial.get(Calendar.MINUTE) / 10),
                (char) ('0' + initial.get(Calendar.MINUTE) % 10)
        };
        final int[] cursor = {0};

        boolean landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(landscape
                ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(4), dp(20), 0);

        LinearLayout leftColumn = new LinearLayout(this);
        leftColumn.setOrientation(LinearLayout.VERTICAL);
        leftColumn.setGravity(Gravity.CENTER);
        LinearLayout displayRow = new LinearLayout(this);
        displayRow.setOrientation(LinearLayout.HORIZONTAL);
        displayRow.setGravity(Gravity.CENTER);
        displayRow.setPadding(0, dp(4), 0, dp(4));
        final TextView[] digitViews = new TextView[4];
        final Runnable[] refreshRef = new Runnable[1];
        for (int i = 0; i < 5; i++) {
            if (i == 2) {
                TextView colon = UiKit.text(this, ":", 27f, Color.WHITE);
                colon.setTypeface(Typeface.DEFAULT_BOLD);
                displayRow.addView(colon);
                continue;
            }
            final int index = i < 2 ? i : i - 1;
            TextView digitView = UiKit.text(this, "", 27f, Color.WHITE);
            digitView.setTypeface(Typeface.DEFAULT_BOLD);
            digitView.setGravity(Gravity.CENTER);
            digitView.setPadding(dp(2), 0, dp(2), 0);
            digitView.setMinWidth(dp(22));
            digitView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cursor[0] = index;
                    if (refreshRef[0] != null) {
                        refreshRef[0].run();
                    }
                }
            });
            displayRow.addView(digitView);
            digitViews[index] = digitView;
        }
        leftColumn.addView(displayRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        final TextView errorView = UiKit.text(this, "", 12f, 0xFFFF8A80);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(0, 0, 0, dp(4));
        leftColumn.addView(errorView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 4; i++) {
                    char c = digits[i];
                    digitViews[i].setText(c >= '0' && c <= '9'
                            ? String.valueOf(c) : "–");
                    int flags = digitViews[i].getPaintFlags();
                    if (i == cursor[0]) {
                        flags |= android.graphics.Paint.UNDERLINE_TEXT_FLAG;
                    } else {
                        flags &= ~android.graphics.Paint.UNDERLINE_TEXT_FLAG;
                    }
                    digitViews[i].setPaintFlags(flags);
                }
            }
        };
        refreshRef[0] = refresh;

        LinearLayout keypad = new LinearLayout(this);
        keypad.setOrientation(LinearLayout.VERTICAL);
        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"清空", "0", "退格"}
        };
        for (String[] labels : rows) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < labels.length; i++) {
                final String label = labels[i];
                TextView key = UiKit.text(this, label, 17f, Color.WHITE);
                key.setGravity(Gravity.CENTER);
                key.setPadding(dp(4), dp(10), dp(4), dp(10));
                key.setClickable(true);
                key.setFocusable(true);
                key.setBackgroundColor(0x00000000);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) {
                    lp.leftMargin = dp(4);
                }
                line.addView(key, lp);
                key.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        errorView.setText("");
                        if ("清空".equals(label)) {
                            for (int d = 0; d < 4; d++) {
                                digits[d] = ' ';
                            }
                            cursor[0] = 0;
                        } else if ("退格".equals(label)) {
                            cursor[0] = (cursor[0] + 3) % 4;
                            digits[cursor[0]] = ' ';
                        } else {
                            digits[cursor[0]] = label.charAt(0);
                            cursor[0] = (cursor[0] + 1) % 4;
                        }
                        refresh.run();
                    }
                });
            }
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lineLp.topMargin = dp(4);
            keypad.addView(line, lineLp);
        }

        if (landscape) {
            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            content.addView(leftColumn, leftLp);
            LinearLayout.LayoutParams keypadLp = new LinearLayout.LayoutParams(dp(240),
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            keypadLp.leftMargin = dp(16);
            content.addView(keypad, keypadLp);
        } else {
            content.addView(leftColumn, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            content.addView(keypad, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        refresh.run();

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("校准实际到期时间（当前 " + formatDeadline(item.expireAt) + "）")
                .setMessage("输入今天的实际到期时间：24 小时制，只能晚于现在。")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", null)
                .create();
        try {
            dialog.getWindow().setType(Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        } catch (Throwable ignored) {
        }
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        BatchItem fresh = findBatch(batchId);
                        if (fresh == null || fresh.deleted) {
                            dialog.dismiss();
                            return;
                        }
                        String raw = new String(digits);
                        if (!raw.matches("[0-9]{4}")) {
                            errorView.setText("请输入 4 位数字，例如 1830");
                            return;
                        }
                        int hour;
                        int minute;
                        try {
                            hour = Integer.parseInt(raw.substring(0, 2));
                            minute = Integer.parseInt(raw.substring(2, 4));
                        } catch (NumberFormatException e) {
                            errorView.setText("请输入 4 位数字，例如 1830");
                            return;
                        }
                        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
                            errorView.setText("小时 00—23，分钟 00—59");
                            return;
                        }
                        Calendar target = Calendar.getInstance();
                        target.set(Calendar.HOUR_OF_DAY, hour);
                        target.set(Calendar.MINUTE, minute);
                        target.set(Calendar.SECOND, 0);
                        target.set(Calendar.MILLISECOND, 0);
                        long at = target.getTimeInMillis();
                        if (at <= System.currentTimeMillis()) {
                            errorView.setText("只能填今天晚于现在的时间");
                            return;
                        }
                        dialog.dismiss();
                        calibrateBatchLocal(fresh, at);
                    }
                });
    }

    private void calibrateBatchLocal(BatchItem item, long newExpireAt) {
        if (item == null || item.deleted) {
            return;
        }
        long now = System.currentTimeMillis();
        if (newExpireAt <= now) {
            Toast.makeText(this, "只能选择今天稍后的时间", Toast.LENGTH_SHORT).show();
            return;
        }
        item.expireAt = newExpireAt;
        item.warnAt = Math.max(0L,
                newExpireAt - AppConfig.leadMinutes(this) * 60000L);
        item.ackWarn = false;
        item.warnAckAt = 0L;
        item.popupAckAt = 0L;
        item.rev = AppConfig.nextRevision(this);
        item.origin = AppConfig.deviceId(this);
        item.updatedAt = now;
        cancelPromptPlayback();
        afterLocalChange();
        Toast.makeText(this, "到期时间已校准为 " + formatDeadline(newExpireAt),
                Toast.LENGTH_SHORT).show();
    }

    private String timerTitle(TimerItem item) {
        if (TimerItem.KIND_BREW.equals(item.kind)) {
            BatchItem source = findBatch(item.sourceBatchId);
            String displayName = source == null ? item.name : batchDisplayName(source);
            return displayName + " · 预制";
        }
        return item.name;
    }

    private String timerDetail(TimerItem item, long now) {
        if (now >= item.endAt) {
            return "已过 " + formatRemaining(now - item.endAt)
                    + " · " + formatDeadline(item.endAt) + " 到点";
        }
        return "剩 " + formatRemaining(item.endAt - now) + " · " + formatDeadline(item.endAt) + " 到点";
    }

    private String batchDetail(BatchItem item, long now) {
        if (now >= item.expireAt) {
            return "已过期 " + formatRemaining(now - item.expireAt) + " · 请立即处理";
        }
        String remain = "剩 " + formatRemaining(item.expireAt - now);
        if (now >= item.warnAt) {
            return "临期 · " + remain + " · " + formatDeadline(item.expireAt) + " 到期";
        }
        return remain + " · " + formatDeadline(item.expireAt) + " 到期";
    }

    private void updateRowTexts(long now) {
        for (RowRef row : rows) {
            if (row.batch) {
                BatchItem item = findBatch(row.id);
                if (item != null && !item.deleted) {
                    row.detail.setText(batchDetail(item, now));
                }
            } else {
                TimerItem item = findTimer(row.id);
                if (item != null && !item.deleted) {
                    row.detail.setText(timerDetail(item, now));
                }
            }
        }
        updateBigTimers(now);
        refreshPopupWindows(now);
    }

    // ------------------------------------------------------------------
    // 报废提醒窗口（临期全局悬浮窗）
    // ------------------------------------------------------------------

    private List<BatchItem> collectWarnWindowItems(long now) {
        List<BatchItem> result = new ArrayList<>();
        if (!AppConfig.batchEnabled(this)) {
            return result;
        }
        for (BatchItem item : batches) {
            if (item.deleted) {
                continue;
            }
            if (now >= item.warnAt && now < item.expireAt
                    && !item.ackWarn && !item.isPopupAckActive(now)) {
                result.add(item);
            }
        }
        Collections.sort(result, new Comparator<BatchItem>() {
            @Override
            public int compare(BatchItem a, BatchItem b) {
                return Long.compare(a.expireAt, b.expireAt);
            }
        });
        return result;
    }

    private void refreshWarnWindow(long now) {
        if (destroyed || temporarilyHidden) {
            hideWarnWindow();
            return;
        }
        List<BatchItem> items = collectWarnWindowItems(now);
        if (items.isEmpty()) {
            hideWarnWindow();
            return;
        }
        StringBuilder signature = new StringBuilder();
        for (BatchItem item : items) {
            signature.append(item.id).append('|').append(batchDisplayName(item)).append(';');
        }
        signature.append('#').append(popupStyleSignature());
        if (warnWindowView == null || !signature.toString().equals(warnWindowSignature)) {
            buildWarnWindow(items, now, signature.toString());
        } else {
            updateWarnWindowTexts(now);
        }
    }

    private void hideWarnWindow() {
        removeWindow(warnWindowView);
        warnWindowView = null;
        warnWindowLp = null;
        warnRows.clear();
        warnWindowSignature = "";
    }

    private void buildWarnWindow(List<BatchItem> items, long now, String signature) {
        hideWarnWindow();
        float ps = popupScale();
        int width = popupWidth();
        int pad = dp(9f * ps);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.round(this, AppConfig.popupBackgroundColor(this),
                9f * ps, 0xFF3A4656));
        root.setPadding(pad, dp(3f * ps), pad, dp(3f * ps));
        root.setAlpha(AppConfig.popupAlphaPercent(this) / 100f);

        TextView title = UiKit.text(this, items.size() + " 项物料即将报废",
                12.5f * ps, WARN_WINDOW_TITLE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView hint = UiKit.text(this,
                "点「已废弃」后不再提醒；点「我知道了」5 分钟后再提醒",
                8.5f * ps, WARN_WINDOW_HINT);
        hint.setPadding(0, dp(1f * ps), 0, dp(2f * ps));
        root.addView(hint);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (BatchItem item : items) {
            list.addView(buildWarnWindowRow(item, now));
        }
        int innerWidth = width - pad * 2;
        int listHeight = Math.min(Math.max(dp(20f * ps), measureHeight(list, innerWidth)),
                dp(160f * ps));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, listHeight));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        buttonsLp.topMargin = dp(3f * ps);
        root.addView(buttons, buttonsLp);

        TextView ackBtn = UiKit.clickableText(this, "我知道了", 11.5f * ps, WARN_WINDOW_BTN_TEXT,
                5f * ps, 3.5f * ps, 6f * ps, WARN_WINDOW_BTN_BG, 0);
        ackBtn.setTypeface(Typeface.DEFAULT_BOLD);
        ackBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ackWarnWindowItems();
            }
        });
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        leftLp.rightMargin = dp(1.5f * ps);
        buttons.addView(ackBtn, leftLp);

        TextView discardBtn = UiKit.clickableText(this, "已废弃", 11.5f * ps, Color.WHITE,
                5f * ps, 3.5f * ps, 6f * ps, UiKit.color(this, R.color.danger), 0);
        discardBtn.setTypeface(Typeface.DEFAULT_BOLD);
        discardBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                discardWarnWindowItems();
            }
        });
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        rightLp.leftMargin = dp(1.5f * ps);
        buttons.addView(discardBtn, rightLp);

        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = root.getMeasuredHeight();
        warnWindowLp = UiKit.overlayParams(this, width, height);
        warnWindowLp.x = dp(8);
        warnWindowLp.y = dp(8);
        warnWindowSignature = signature;
        if (addOverlay(root, warnWindowLp)) {
            warnWindowView = root;
        } else {
            warnWindowLp = null;
            warnWindowSignature = "";
        }
    }

    private View buildWarnWindowRow(BatchItem item, long now) {
        float ps = popupScale();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(1.5f * ps), 0, dp(1.5f * ps));

        TextView dot = UiKit.text(this, "●", 9f * ps, WARN_WINDOW_DOT);
        row.addView(dot);

        TextView name = UiKit.text(this, batchDisplayName(item), 12f * ps, WARN_WINDOW_NAME);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.leftMargin = dp(1.5f * ps);
        row.addView(name, nameLp);

        TextView right = UiKit.text(this, warnWindowRightText(item, now),
                9.5f * ps, WARN_WINDOW_ACCENT);
        right.setSingleLine(true);
        row.addView(right);

        TextView warnIcon = UiKit.text(this, "⚠", 9f * ps, WARN_WINDOW_TITLE);
        warnIcon.setPadding(dp(1f * ps), 0, 0, 0);
        row.addView(warnIcon);

        warnRows.add(new WarnRowRef(item.id, right));
        return row;
    }

    private void updateWarnWindowTexts(long now) {
        for (WarnRowRef ref : warnRows) {
            BatchItem item = findBatch(ref.id);
            if (item != null) {
                ref.right.setText(warnWindowRightText(item, now));
            }
        }
    }

    private String warnWindowRightText(BatchItem item, long now) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(item.expireAt);
        String clock = String.format(Locale.US, "%02d:%02d",
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
        long remainMs = Math.max(0L, item.expireAt - now);
        long minutes = Math.max(1L, (remainMs + 59999L) / 60000L);
        return clock + " · 剩 " + minutes + " 分";
    }

    private void ackWarnWindowItems() {
        long now = System.currentTimeMillis();
        List<BatchItem> items = collectWarnWindowItems(now);
        if (items.isEmpty()) {
            return;
        }
        for (BatchItem item : items) {
            item.popupAckAt = now;
            item.rev = AppConfig.nextRevision(this);
            item.origin = AppConfig.deviceId(this);
            item.updatedAt = now;
        }
        cancelPromptPlayback();
        afterLocalChange();
        Toast.makeText(this, "已知道了，5 分钟后再提醒", Toast.LENGTH_SHORT).show();
    }

    private void discardWarnWindowItems() {
        long now = System.currentTimeMillis();
        List<BatchItem> items = collectWarnWindowItems(now);
        if (items.isEmpty()) {
            return;
        }
        int count = 0;
        for (BatchItem item : items) {
            if (item.deleted) {
                continue;
            }
            item.deleted = true;
            item.rev = AppConfig.nextRevision(this);
            item.origin = AppConfig.deviceId(this);
            item.updatedAt = now;
            deleteLinkedTimers(item.id, now);
            count++;
        }
        if (count == 0) {
            return;
        }
        cancelPromptPlayback();
        afterLocalChange();
        Toast.makeText(this, "已废弃 " + count + " 项物料，不再提醒", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------
    // 其他全局弹窗：已到期、预制完成，以及统一样式/布局
    // ------------------------------------------------------------------

    private String popupStyleSignature() {
        return AppConfig.popupScalePercent(this) + "/"
                + AppConfig.popupAlphaPercent(this) + "/"
                + Integer.toHexString(AppConfig.popupBackgroundColor(this));
    }

    private float popupScale() {
        return AppConfig.popupScalePercent(this) / 100f;
    }

    private int popupWidth() {
        float scale = popupScale();
        int base = Math.min(dp(220), screenW - dp(24));
        return Math.min(screenW - dp(16), Math.max(dp(100), Math.round(base * scale)));
    }

    private void refreshPopupWindows(long now) {
        if (popupRefreshPaused) {
            return;
        }
        if (!AppConfig.popupEnabled(this)) {
            hideAllPopupWindows();
            return;
        }
        refreshWarnWindow(now);
        refreshExpiredWindow(now);
        refreshBrewDoneWindow(now);
        layoutPopupWindows();
    }

    private void hideAllPopupWindows() {
        hideWarnWindow();
        hideExpiredWindow();
        hideBrewDoneWindow();
    }

    private void layoutPopupWindows() {
        int margin = dp(8);
        int gap = dp(8);
        int top = margin;
        // 从上到下：已到期 → 临期 → 预制（泡好了），全部贴靠屏幕右上角。
        if (expiredWindowView != null && expiredWindowLp != null) {
            expiredWindowLp.x = Math.max(0, screenW - expiredWindowLp.width - margin);
            expiredWindowLp.y = top;
            try {
                windowManager.updateViewLayout(expiredWindowView, expiredWindowLp);
            } catch (Throwable ignored) {
            }
            top += expiredWindowLp.height + gap;
        }
        if (warnWindowView != null && warnWindowLp != null) {
            warnWindowLp.x = Math.max(0, screenW - warnWindowLp.width - margin);
            warnWindowLp.y = top;
            try {
                windowManager.updateViewLayout(warnWindowView, warnWindowLp);
            } catch (Throwable ignored) {
            }
            top += warnWindowLp.height + gap;
        }
        if (brewDoneWindowView != null && brewDoneWindowLp != null) {
            brewDoneWindowLp.x = Math.max(0, screenW - brewDoneWindowLp.width - margin);
            brewDoneWindowLp.y = top;
            try {
                windowManager.updateViewLayout(brewDoneWindowView, brewDoneWindowLp);
            } catch (Throwable ignored) {
            }
        }
    }

    // ---- 已到期窗口 ----

    private List<BatchItem> collectExpiredWindowItems(long now) {
        List<BatchItem> result = new ArrayList<>();
        if (!AppConfig.batchEnabled(this)) {
            return result;
        }
        for (BatchItem item : batches) {
            if (!item.deleted && now >= item.expireAt) {
                result.add(item);
            }
        }
        Collections.sort(result, new Comparator<BatchItem>() {
            @Override
            public int compare(BatchItem a, BatchItem b) {
                return Long.compare(a.expireAt, b.expireAt);
            }
        });
        return result;
    }

    private void refreshExpiredWindow(long now) {
        if (destroyed || temporarilyHidden) {
            hideExpiredWindow();
            return;
        }
        List<BatchItem> items = collectExpiredWindowItems(now);
        if (items.isEmpty()) {
            hideExpiredWindow();
            return;
        }
        StringBuilder signature = new StringBuilder();
        for (BatchItem item : items) {
            signature.append(item.id).append('|').append(batchDisplayName(item)).append(';');
        }
        signature.append('#').append(popupStyleSignature());
        if (expiredWindowView == null || !signature.toString().equals(expiredWindowSignature)) {
            buildExpiredWindow(items, now, signature.toString());
        } else {
            updateExpiredWindowTexts(now);
        }
    }

    private void hideExpiredWindow() {
        removeWindow(expiredWindowView);
        expiredWindowView = null;
        expiredWindowLp = null;
        expiredRows.clear();
        expiredWindowSignature = "";
    }

    private void buildExpiredWindow(List<BatchItem> items, long now, String signature) {
        hideExpiredWindow();
        float ps = popupScale();
        int width = popupWidth();
        int pad = dp(9f * ps);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.round(this, AppConfig.popupBackgroundColor(this),
                9f * ps, 0xFF3A4656));
        root.setPadding(pad, dp(3f * ps), pad, dp(3f * ps));
        root.setAlpha(AppConfig.popupAlphaPercent(this) / 100f);

        TextView title = UiKit.text(this, items.size() + " 项物料已到期",
                12.5f * ps, WARN_WINDOW_ACCENT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView hint = UiKit.text(this,
                "请立即废弃，处理后点「已处理」", 8.5f * ps, WARN_WINDOW_HINT);
        hint.setPadding(0, dp(1f * ps), 0, dp(2f * ps));
        root.addView(hint);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (BatchItem item : items) {
            list.addView(buildExpiredWindowRow(item, now));
        }
        int innerWidth = width - pad * 2;
        int listHeight = Math.min(Math.max(dp(20f * ps), measureHeight(list, innerWidth)),
                dp(160f * ps));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, listHeight));

        TextView discardBtn = UiKit.clickableText(this, "已处理", 11.5f * ps, Color.WHITE,
                5f * ps, 3.5f * ps, 6f * ps, UiKit.color(this, R.color.danger), 0);
        discardBtn.setTypeface(Typeface.DEFAULT_BOLD);
        discardBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                discardExpiredWindowItems();
            }
        });
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = dp(3f * ps);
        root.addView(discardBtn, btnLp);

        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = root.getMeasuredHeight();
        expiredWindowLp = UiKit.overlayParams(this, width, height);
        expiredWindowLp.x = dp(8);
        expiredWindowLp.y = dp(8);
        expiredWindowSignature = signature;
        if (addOverlay(root, expiredWindowLp)) {
            expiredWindowView = root;
        } else {
            expiredWindowLp = null;
            expiredWindowSignature = "";
        }
    }

    private View buildExpiredWindowRow(BatchItem item, long now) {
        float ps = popupScale();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(1.5f * ps), 0, dp(1.5f * ps));

        TextView dot = UiKit.text(this, "●", 9f * ps, WARN_WINDOW_ACCENT);
        row.addView(dot);

        TextView name = UiKit.text(this, batchDisplayName(item), 12f * ps, WARN_WINDOW_NAME);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.leftMargin = dp(1.5f * ps);
        row.addView(name, nameLp);

        TextView right = UiKit.text(this, expiredWindowRightText(item, now),
                9.5f * ps, WARN_WINDOW_ACCENT);
        right.setSingleLine(true);
        row.addView(right);
        expiredRows.add(new WarnRowRef(item.id, right));
        return row;
    }

    private void updateExpiredWindowTexts(long now) {
        for (WarnRowRef ref : expiredRows) {
            BatchItem item = findBatch(ref.id);
            if (item != null) {
                ref.right.setText(expiredWindowRightText(item, now));
            }
        }
    }

    private String expiredWindowRightText(BatchItem item, long now) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(item.expireAt);
        String clock = String.format(Locale.US, "%02d:%02d",
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
        long minutes = Math.max(0L, (now - item.expireAt) / 60000L);
        return clock + " · 已超 " + minutes + " 分";
    }

    private void discardExpiredWindowItems() {
        long now = System.currentTimeMillis();
        List<BatchItem> items = collectExpiredWindowItems(now);
        if (items.isEmpty()) {
            return;
        }
        int count = 0;
        for (BatchItem item : items) {
            if (item.deleted) {
                continue;
            }
            item.deleted = true;
            item.rev = AppConfig.nextRevision(this);
            item.origin = AppConfig.deviceId(this);
            item.updatedAt = now;
            deleteLinkedTimers(item.id, now);
            count++;
        }
        if (count == 0) {
            return;
        }
        cancelPromptPlayback();
        afterLocalChange();
        Toast.makeText(this, "已处理 " + count + " 项物料，不再提醒", Toast.LENGTH_SHORT).show();
    }

    // ---- 预制完成（泡好了）窗口 ----

    private List<TimerItem> collectBrewDoneWindowItems(long now) {
        List<TimerItem> result = new ArrayList<>();
        for (TimerItem item : timers) {
            if (!item.deleted && TimerItem.KIND_BREW.equals(item.kind) && now >= item.endAt) {
                result.add(item);
            }
        }
        Collections.sort(result, new Comparator<TimerItem>() {
            @Override
            public int compare(TimerItem a, TimerItem b) {
                return Long.compare(a.endAt, b.endAt);
            }
        });
        return result;
    }

    private void refreshBrewDoneWindow(long now) {
        if (destroyed || temporarilyHidden) {
            hideBrewDoneWindow();
            return;
        }
        List<TimerItem> items = collectBrewDoneWindowItems(now);
        if (items.isEmpty()) {
            hideBrewDoneWindow();
            return;
        }
        StringBuilder signature = new StringBuilder();
        for (TimerItem item : items) {
            signature.append(item.id).append('|').append(brewDoneDisplayName(item)).append(';');
        }
        signature.append('#').append(popupStyleSignature());
        if (brewDoneWindowView == null
                || !signature.toString().equals(brewDoneWindowSignature)) {
            buildBrewDoneWindow(items, signature.toString());
        }
    }

    private void hideBrewDoneWindow() {
        removeWindow(brewDoneWindowView);
        brewDoneWindowView = null;
        brewDoneWindowLp = null;
        brewDoneWindowSignature = "";
    }

    private String brewDoneDisplayName(TimerItem item) {
        BatchItem source = findBatch(item.sourceBatchId);
        if (source != null && !source.deleted) {
            return batchDisplayName(source);
        }
        return item.name == null ? "" : item.name;
    }

    private void buildBrewDoneWindow(List<TimerItem> items, String signature) {
        hideBrewDoneWindow();
        float ps = popupScale();
        int width = popupWidth();
        int pad = dp(9f * ps);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.round(this, AppConfig.popupBackgroundColor(this),
                9f * ps, 0xFF3A4656));
        root.setPadding(pad, dp(3f * ps), pad, dp(3f * ps));
        root.setAlpha(AppConfig.popupAlphaPercent(this) / 100f);

        String titleText;
        if (items.size() == 1) {
            titleText = brewDoneDisplayName(items.get(0)) + " 预制完成";
        } else {
            titleText = items.size() + " 项预制完成";
        }
        TextView title = UiKit.text(this, titleText, 12.5f * ps, POPUP_LIGHT_BLUE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView hint = UiKit.text(this,
                "已处理后点下面按钮，关闭提醒", 8.5f * ps, WARN_WINDOW_HINT);
        hint.setPadding(0, dp(1f * ps), 0, dp(2f * ps));
        root.addView(hint);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (TimerItem item : items) {
            list.addView(buildBrewDoneWindowRow(item));
        }
        int innerWidth = width - pad * 2;
        int listHeight = Math.min(Math.max(dp(20f * ps), measureHeight(list, innerWidth)),
                dp(160f * ps));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, listHeight));

        TextView doneBtn = UiKit.clickableText(this, "已处理", 11.5f * ps, Color.WHITE,
                5f * ps, 3.5f * ps, 6f * ps, POPUP_GREEN_BTN, 0);
        doneBtn.setTypeface(Typeface.DEFAULT_BOLD);
        doneBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finishBrewDoneWindowItems();
            }
        });
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = dp(3f * ps);
        root.addView(doneBtn, btnLp);

        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = root.getMeasuredHeight();
        brewDoneWindowLp = UiKit.overlayParams(this, width, height);
        brewDoneWindowLp.x = dp(8);
        brewDoneWindowLp.y = dp(8);
        brewDoneWindowSignature = signature;
        if (addOverlay(root, brewDoneWindowLp)) {
            brewDoneWindowView = root;
        } else {
            brewDoneWindowLp = null;
            brewDoneWindowSignature = "";
        }
    }

    private View buildBrewDoneWindowRow(TimerItem item) {
        float ps = popupScale();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(1.5f * ps), 0, dp(1.5f * ps));

        TextView dot = UiKit.text(this, "●", 9f * ps, POPUP_LIGHT_BLUE);
        row.addView(dot);

        TextView name = UiKit.text(this, brewDoneDisplayName(item), 12f * ps, WARN_WINDOW_NAME);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.leftMargin = dp(1.5f * ps);
        row.addView(name, nameLp);

        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(item.endAt);
        String clock = String.format(Locale.US, "%02d:%02d",
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
        TextView right = UiKit.text(this, "泡好于 " + clock, 9.5f * ps, WARN_WINDOW_HINT);
        right.setSingleLine(true);
        row.addView(right);
        return row;
    }

    private void finishBrewDoneWindowItems() {
        long now = System.currentTimeMillis();
        List<TimerItem> items = collectBrewDoneWindowItems(now);
        if (items.isEmpty()) {
            return;
        }
        int count = 0;
        for (TimerItem item : items) {
            if (item.deleted) {
                continue;
            }
            item.deleted = true;
            item.rev = AppConfig.nextRevision(this);
            item.origin = AppConfig.deviceId(this);
            item.updatedAt = now;
            count++;
        }
        if (count == 0) {
            return;
        }
        cancelPromptPlayback();
        afterLocalChange();
        Toast.makeText(this, "已处理，关闭提醒", Toast.LENGTH_SHORT).show();
    }

    private void attachTaskDrag(View handle) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            float downRawX;
            float downRawY;
            int startX;
            int startY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (taskLp == null || taskView == null) {
                    return false;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_OUTSIDE:
                        if (!AppConfig.taskPanelPinned(TimerService.this)) {
                            resetCustomBatchFormState();
                            taskCollapsed = true;
                            AppConfig.setTaskPanelOpened(TimerService.this, false);
                            renderTaskPanel();
                        }
                        return true;
                    case MotionEvent.ACTION_DOWN:
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        startX = taskLp.x;
                        startY = taskLp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        taskLp.x = UiKit.clamp(startX + (int) (event.getRawX() - downRawX),
                                0, Math.max(0, screenW - taskLp.width));
                        taskLp.y = UiKit.clamp(startY + (int) (event.getRawY() - downRawY),
                                0, Math.max(0, screenH - Math.max(dp(60), taskView.getHeight())));
                        try {
                            windowManager.updateViewLayout(taskView, taskLp);
                        } catch (Throwable ignored) {
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        positionPrefs.edit().putInt("task_x", taskLp.x).putInt("task_y", taskLp.y).apply();
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // Small UI / formatting utilities
    // ------------------------------------------------------------------

    private int measureHeight(View view, int widthPx) {
        view.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return view.getMeasuredHeight();
    }

    private boolean addOverlay(View view, WindowManager.LayoutParams lp) {
        try {
            windowManager.addView(view, lp);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "addOverlay failed", t);
            return false;
        }
    }

    private void removeWindow(View view) {
        if (view == null) {
            return;
        }
        try {
            // Do not gate this on isAttachedToWindow(): a view added to the
            // WindowManager may not report attached yet if a state change
            // arrives in the same main-loop turn. removeViewImmediate still
            // removes it safely on API 21 and avoids ghost panels.
            windowManager.removeViewImmediate(view);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isAttached(View view) {
        return view != null && view.isAttachedToWindow();
    }

    private String formatRemaining(long millis) {
        if (millis < 0L) {
            millis = -millis;
        }
        long totalSeconds = (millis + (millis > 0L ? 999L : 0L)) / 1000L;
        long h = totalSeconds / 3600L;
        long m = (totalSeconds % 3600L) / 60L;
        long s = totalSeconds % 60L;
        if (h > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    private String formatDeadline(long at) {
        Calendar target = Calendar.getInstance();
        target.setTimeInMillis(at);
        Calendar now = Calendar.getInstance();
        boolean sameDay = target.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                && target.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR);
        String clock = String.format(Locale.US, "%02d:%02d",
                target.get(Calendar.HOUR_OF_DAY), target.get(Calendar.MINUTE));
        if (sameDay) {
            return clock;
        }
        return (target.get(Calendar.MONTH) + 1) + "月"
                + target.get(Calendar.DAY_OF_MONTH) + "日 " + clock;
    }

    /**
     * 大倒计时标题专用的相对日期：当天只显示 HH:mm，次日显示「次日 HH:mm」，
     * 更远显示「N天后 HH:mm」，过去的日期显示「昨天 / N天前」，不出现年月日。
     */
    private String formatBigTimerDeadline(long at) {
        Calendar target = Calendar.getInstance();
        target.setTimeInMillis(at);
        Calendar now = Calendar.getInstance();
        String clock = String.format(Locale.US, "%02d:%02d",
                target.get(Calendar.HOUR_OF_DAY), target.get(Calendar.MINUTE));
        Calendar targetDay = (Calendar) target.clone();
        targetDay.set(Calendar.HOUR_OF_DAY, 0);
        targetDay.set(Calendar.MINUTE, 0);
        targetDay.set(Calendar.SECOND, 0);
        targetDay.set(Calendar.MILLISECOND, 0);
        Calendar nowDay = (Calendar) now.clone();
        nowDay.set(Calendar.HOUR_OF_DAY, 0);
        nowDay.set(Calendar.MINUTE, 0);
        nowDay.set(Calendar.SECOND, 0);
        nowDay.set(Calendar.MILLISECOND, 0);
        long dayDiff = Math.round(
                (targetDay.getTimeInMillis() - nowDay.getTimeInMillis()) / 86400000.0);
        if (dayDiff == 0L) {
            return clock;
        }
        if (dayDiff == 1L) {
            return "次日 " + clock;
        }
        if (dayDiff > 1L) {
            return dayDiff + "天后 " + clock;
        }
        if (dayDiff == -1L) {
            return "昨天 " + clock;
        }
        return (-dayDiff) + "天前 " + clock;
    }

    private static String formatShortMinutes(int minutes) {
        if (minutes >= 60) {
            int h = minutes / 60;
            int m = minutes % 60;
            if (m == 0) {
                return h + " 小时";
            }
            return h + " 小时 " + m + " 分";
        }
        return minutes + " 分钟";
    }
}
