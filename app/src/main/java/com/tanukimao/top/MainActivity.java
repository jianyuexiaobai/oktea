package com.tanukimao.top;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.InputFilter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.EditorInfo;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.HashSet;
import java.util.Set;

/** Settings screen: tea catalog, expiry reminders, LAN switch and overlay tuning. */
public class MainActivity extends Activity {
    private static final int REQUEST_OVERLAY = 2001;
    private static final int REQUEST_NOTIFICATIONS = 2002;

    private TextView tvDeviceInfo;
    private TextView tvBallState;
    private TextView tvOverlayHint;
    private TextView btnToggleBall;
    private TextView btnOpenTeaSettings;
    private TextView btnOpenWindowSettings;
    private TextView btnOpenBigTimerSettings;
    private TextView btnOpenPopupSettings;
    private TextView btnAddTea;
    private TextView tvBatchSummary;
    private TextView tvLanStatus;
    private LinearLayout llLanActions;
    private TextView btnLanStateSync;
    private TextView btnLanSettingsSync;
    private TextView btnLanSettingsSend;
    private LinearLayout llLanActiveDevices;
    private LinearLayout llLanBlacklistDevices;
    private TextView tvLanActiveEmpty;
    private TextView tvLanBlacklistEmpty;
    private TextView btnApplyLanHeartbeat;
    private TextView tvLanHeartbeatHint;
    private EditText etLanHeartbeat;
    private Switch swLanSettingsReceive;
    private TextView btnResetPosition;
    private TextView tvAbout;
    private TextView tvBallSizeValue;
    private TextView tvBallAlphaValue;
    private CheckBox cbBallHideEnabled;
    private LinearLayout llBallHideSeconds;
    private EditText etBallHideSeconds;
    private TextView tvCardSizeValue;
    private TextView tvPromptRepeatValue;
    private TextView tvBigAlphaValue;
    private TextView tvBigScaleValue;
    private LinearLayout llTeas;
    private LinearLayout llLead;
    private LinearLayout llBigBgPalette;
    private LinearLayout llBigFontPalette;
    private Switch swBatch;
    private Switch swTaskPin;
    private Switch swLan;
    private Switch swPopupEnabled;
    private CheckBox cbMenuTea;
    private CheckBox cbMenuCustom;
    private CheckBox cbMenuBatch;
    private CheckBox cbBigClickThrough;
    private SeekBar sbBallSize;
    private SeekBar sbBallAlpha;
    private SeekBar sbCardSize;
    private SeekBar sbPromptRepeat;
    private SeekBar sbBigAlpha;
    private SeekBar sbBigScale;
    private EditText etBigBgRgb;
    private EditText etBigFontRgb;
    private TextView tvPopupScaleValue;
    private TextView tvPopupAlphaValue;
    private LinearLayout llPopupBgPalette;
    private LinearLayout llPopupSettingsBody;
    private LinearLayout llPopupPreviewHost;
    private SeekBar sbPopupScale;
    private SeekBar sbPopupAlpha;
    private EditText etPopupBgRgb;

    private static final int[] BIG_BG_PALETTE = {
            0xFF0B3D36, 0xFF1F2937, 0xFF4A2915, 0xFF4C1D95,
            0xFF1E3A8A, 0xFF7F1D1D, 0xFF111111, 0xFF2F3E2E
    };
    private static final int[] BIG_FONT_PALETTE = {
            0xFFFFFFFF, 0xFFFFE08A, 0xFFA7F3D0, 0xFFBAE6FD,
            0xFFFBCFE8, 0xFFFFCC80, 0xFFD1C4E9, 0xFFE0E0E0
    };
    private static final int[] POPUP_BG_PALETTE = {
            0xFF1E2530, 0xFF1F2937, 0xFF111111, 0xFF2C3744,
            0xFF0B3D36, 0xFF4C1D95, 0xFF1E3A8A, 0xFF7F1D1D
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean resumed;
    private boolean settingsChangedWhilePaused;
    private boolean suppressListeners;
    private final Set<String> lanSelectedTargetIds = new HashSet<>();
    private String lanListsSignature = "";
    private boolean settingsAppliedReceiverRegistered;
    private final BroadcastReceiver settingsAppliedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (resumed) {
                recreate();
            } else {
                settingsChangedWhilePaused = true;
                if (llLanActiveDevices != null) {
                    updateLanStatus();
                }
            }
        }
    };
    private final Runnable reloadRunnable = new Runnable() {
        @Override
        public void run() {
            if (TimerService.isRunning()) {
                TimerService.reload(MainActivity.this);
            }
        }
    };
    private final Runnable statusTicker = new Runnable() {
        @Override
        public void run() {
            if (!resumed) {
                return;
            }
            updateBallUi();
            updateLanStatus();
            updateBatchSummary();
            handler.postDelayed(this, 1000L);
        }
    };
    private final Runnable lanDialogRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (llLanActiveDevices == null) {
                return;
            }
            refreshLanSettingsDialogLists(false);
            handler.postDelayed(this, 1000L);
        }
    };

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        IntentFilter settingsFilter = new IntentFilter(TimerService.ACTION_SETTINGS_APPLIED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(settingsAppliedReceiver, settingsFilter,
                    Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(settingsAppliedReceiver, settingsFilter);
        }
        settingsAppliedReceiverRegistered = true;
        bindViews();
        tvDeviceInfo.setText(describeDevice());
        tvAbout.setText("It's Ok Tea · 开源 MIT 许可 · 版本 " + versionName());

        btnToggleBall.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (TimerService.isRunning()) {
                    TimerService.stop(MainActivity.this);
                    Toast.makeText(MainActivity.this, "悬浮球已关闭；记录保留，重新开启会恢复", Toast.LENGTH_SHORT).show();
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            updateBallUi();
                        }
                    }, 250L);
                } else {
                    enableBall();
                }
            }
        });

        btnResetPosition.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                TimerService.requestResetPositions(MainActivity.this);
                Toast.makeText(MainActivity.this, "悬浮球和面板位置已重置", Toast.LENGTH_SHORT).show();
            }
        });

        swBatch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (suppressListeners) {
                    return;
                }
                AppConfig.setBatchEnabled(MainActivity.this, isChecked);
                buildLeadOptions();
                updateBatchSummary();
                notifyServiceReload();
            }
        });

        swTaskPin.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (suppressListeners) {
                    return;
                }
                AppConfig.setTaskPanelPinned(MainActivity.this, isChecked);
                notifyServiceReload();
            }
        });

        swLan.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (suppressListeners) {
                    return;
                }
                AppConfig.setLanEnabled(MainActivity.this, isChecked);
                notifyServiceReload();
                updateLanStatus();
                if (isChecked) {
                    Toast.makeText(MainActivity.this,
                            "局域网同步已开启：所有设备都打开后会自动发现",
                            Toast.LENGTH_LONG).show();
                }
            }
        });
        btnLanStateSync.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestImmediateLanStateSync();
            }
        });
        btnLanSettingsSync.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openLanSyncSettingsDialog();
            }
        });

        bindCountSeekBar(sbPromptRepeat, tvPromptRepeatValue,
                AppConfig.PROMPT_REPEAT_MIN, AppConfig.PROMPT_REPEAT_MAX,
                AppConfig.promptRepeatCount(this), new IntSetter() {
                    @Override
                    public void set(int value) {
                        AppConfig.setPromptRepeatCount(MainActivity.this, value);
                    }
                });
        btnOpenTeaSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openTeaSettingsDialog();
            }
        });
        btnOpenWindowSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWindowSettingsDialog();
            }
        });
        btnOpenBigTimerSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openBigTimerSettingsDialog();
            }
        });
        btnOpenPopupSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPopupSettingsDialog();
            }
        });

        syncSettingsToUi();
        buildLeadOptions();
        updateBallUi();
        updateLanStatus();
        updateBatchSummary();
    }

    private void bindViews() {
        tvDeviceInfo = (TextView) findViewById(R.id.tv_device_info);
        tvBallState = (TextView) findViewById(R.id.tv_ball_state);
        tvOverlayHint = (TextView) findViewById(R.id.tv_overlay_hint);
        btnToggleBall = (TextView) findViewById(R.id.btn_toggle_ball);
        btnResetPosition = (TextView) findViewById(R.id.btn_reset_position);
        btnOpenTeaSettings = (TextView) findViewById(R.id.btn_open_tea_settings);
        btnOpenWindowSettings = (TextView) findViewById(R.id.btn_open_window_settings);
        btnOpenBigTimerSettings = (TextView) findViewById(R.id.btn_open_big_timer_settings);
        btnOpenPopupSettings = (TextView) findViewById(R.id.btn_open_popup_settings);
        tvBatchSummary = (TextView) findViewById(R.id.tv_batch_summary);
        tvLanStatus = (TextView) findViewById(R.id.tv_lan_status);
        llLanActions = (LinearLayout) findViewById(R.id.ll_lan_actions);
        btnLanStateSync = (TextView) findViewById(R.id.btn_lan_state_sync);
        btnLanSettingsSync = (TextView) findViewById(R.id.btn_lan_settings_sync);
        tvAbout = (TextView) findViewById(R.id.tv_about);
        llLead = (LinearLayout) findViewById(R.id.ll_lead);
        swBatch = (Switch) findViewById(R.id.sw_batch);
        swTaskPin = (Switch) findViewById(R.id.sw_task_pin);
        swLan = (Switch) findViewById(R.id.sw_lan);
        sbPromptRepeat = (SeekBar) findViewById(R.id.sb_prompt_repeat);
        tvPromptRepeatValue = (TextView) findViewById(R.id.tv_prompt_repeat_value);
    }

    private void openTeaSettingsDialog() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_settings_tea, null);
        llTeas = (LinearLayout) content.findViewById(R.id.ll_teas);
        btnAddTea = (TextView) content.findViewById(R.id.btn_add_tea);
        btnAddTea.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTeaDialog(null);
            }
        });
        refreshTeaList();
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("物料设置")
                .setView(content)
                .setPositiveButton("关闭", null)
                .create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                llTeas = null;
                btnAddTea = null;
            }
        });
        dialog.show();
    }

    private void openWindowSettingsDialog() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_settings_window, null);
        tvBallSizeValue = (TextView) content.findViewById(R.id.tv_ball_size_value);
        tvBallAlphaValue = (TextView) content.findViewById(R.id.tv_ball_alpha_value);
        cbBallHideEnabled = (CheckBox) content.findViewById(R.id.cb_ball_hide_enabled);
        llBallHideSeconds = (LinearLayout) content.findViewById(R.id.ll_ball_hide_seconds);
        etBallHideSeconds = (EditText) content.findViewById(R.id.et_ball_hide_seconds);
        tvCardSizeValue = (TextView) content.findViewById(R.id.tv_card_size_value);
        cbMenuTea = (CheckBox) content.findViewById(R.id.cb_menu_tea);
        cbMenuCustom = (CheckBox) content.findViewById(R.id.cb_menu_custom);
        cbMenuBatch = (CheckBox) content.findViewById(R.id.cb_menu_batch);
        sbBallSize = (SeekBar) content.findViewById(R.id.sb_ball_size);
        sbBallAlpha = (SeekBar) content.findViewById(R.id.sb_ball_alpha);
        sbCardSize = (SeekBar) content.findViewById(R.id.sb_card_size);

        bindSeekBar(sbBallSize, tvBallSizeValue, 70, 130, AppConfig.ballScale(this),
                new IntSetter() {
                    @Override
                    public void set(int value) {
                        AppConfig.setBallScale(MainActivity.this, value);
                    }
                });
        bindSeekBar(sbBallAlpha, tvBallAlphaValue, 30, 100, AppConfig.ballAlphaPercent(this),
                new IntSetter() {
                    @Override
                    public void set(int value) {
                        AppConfig.setBallAlphaPercent(MainActivity.this, value);
                    }
                });
        etBallHideSeconds.setText(String.valueOf(AppConfig.ballHideSeconds(this)));
        cbBallHideEnabled.setChecked(AppConfig.ballHideEnabled(this));
        llBallHideSeconds.setVisibility(cbBallHideEnabled.isChecked()
                ? View.VISIBLE : View.GONE);
        bindMenuCheckBox(cbBallHideEnabled, new MenuToggle() {
            @Override
            public void set(boolean value) {
                AppConfig.setBallHideEnabled(MainActivity.this, value);
                llBallHideSeconds.setVisibility(value ? View.VISIBLE : View.GONE);
                if (value) {
                    etBallHideSeconds.setText(
                            String.valueOf(AppConfig.ballHideSeconds(MainActivity.this)));
                    etBallHideSeconds.setError(null);
                }
            }
        });
        content.findViewById(R.id.btn_apply_ball_hide_seconds).setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        applyBallHideSeconds();
                    }
                });
        etBallHideSeconds.setOnEditorActionListener(
                new TextView.OnEditorActionListener() {
                    @Override
                    public boolean onEditorAction(TextView v, int actionId,
                                                  android.view.KeyEvent event) {
                        if (actionId == EditorInfo.IME_ACTION_DONE) {
                            applyBallHideSeconds();
                            return true;
                        }
                        return false;
                    }
                });
        etBallHideSeconds.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InputMethodManager imm =
                        (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        });
        bindSeekBar(sbCardSize, tvCardSizeValue, 70, 130, AppConfig.cardScale(this),
                new IntSetter() {
                    @Override
                    public void set(int value) {
                        AppConfig.setCardScale(MainActivity.this, value);
                    }
                });
        cbMenuTea.setChecked(AppConfig.showTea(this));
        cbMenuCustom.setChecked(AppConfig.showCustom(this));
        cbMenuBatch.setChecked(AppConfig.showBatch(this));
        bindMenuCheckBox(cbMenuTea, new MenuToggle() {
            @Override
            public void set(boolean value) {
                AppConfig.setShowTea(MainActivity.this, value);
            }
        });
        bindMenuCheckBox(cbMenuCustom, new MenuToggle() {
            @Override
            public void set(boolean value) {
                AppConfig.setShowCustom(MainActivity.this, value);
            }
        });
        bindMenuCheckBox(cbMenuBatch, new MenuToggle() {
            @Override
            public void set(boolean value) {
                AppConfig.setShowBatch(MainActivity.this, value);
            }
        });
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("悬浮窗设置")
                .setView(content)
                .setPositiveButton("关闭", null)
                .create();
        dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                tvBallSizeValue = null;
                tvBallAlphaValue = null;
                cbBallHideEnabled = null;
                llBallHideSeconds = null;
                etBallHideSeconds = null;
                tvCardSizeValue = null;
                cbMenuTea = null;
                cbMenuCustom = null;
                cbMenuBatch = null;
                sbBallSize = null;
                sbBallAlpha = null;
                sbCardSize = null;
            }
        });
        dialog.show();
    }

    private void openBigTimerSettingsDialog() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_settings_big_timer, null);
        sbBigAlpha = (SeekBar) content.findViewById(R.id.sb_big_alpha);
        sbBigScale = (SeekBar) content.findViewById(R.id.sb_big_scale);
        tvBigAlphaValue = (TextView) content.findViewById(R.id.tv_big_alpha_value);
        tvBigScaleValue = (TextView) content.findViewById(R.id.tv_big_scale_value);
        llBigBgPalette = (LinearLayout) content.findViewById(R.id.ll_big_bg_palette);
        llBigFontPalette = (LinearLayout) content.findViewById(R.id.ll_big_font_palette);
        etBigBgRgb = (EditText) content.findViewById(R.id.et_big_bg_rgb);
        etBigFontRgb = (EditText) content.findViewById(R.id.et_big_font_rgb);
        cbBigClickThrough = (CheckBox) content.findViewById(R.id.cb_big_click_through);
        bindSeekBar(sbBigAlpha, tvBigAlphaValue,
                AppConfig.BIG_TIMER_ALPHA_MIN, AppConfig.BIG_TIMER_ALPHA_MAX,
                AppConfig.bigTimerAlphaPercent(this), new IntSetter() {
                    @Override
                    public void set(int value) {
                        AppConfig.setBigTimerAlphaPercent(MainActivity.this, value);
                    }
                });
        bindSeekBar(sbBigScale, tvBigScaleValue,
                AppConfig.BIG_TIMER_SCALE_MIN, AppConfig.BIG_TIMER_SCALE_MAX,
                AppConfig.bigTimerScalePercent(this), new IntSetter() {
                    @Override
                    public void set(int value) {
                        AppConfig.setBigTimerScalePercent(MainActivity.this, value);
                    }
                });
        buildBigTimerPalettes();
        syncBigRgbInputs();
        content.findViewById(R.id.btn_apply_big_bg_rgb).setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        applyBigRgbColor(true);
                    }
                });
        content.findViewById(R.id.btn_apply_big_font_rgb).setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        applyBigRgbColor(false);
                    }
                });
        etBigBgRgb.setOnEditorActionListener(rgbEditorAction(true));
        etBigFontRgb.setOnEditorActionListener(rgbEditorAction(false));
        View.OnClickListener showRgbKeyboard = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InputMethodManager imm =
                        (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        };
        etBigBgRgb.setOnClickListener(showRgbKeyboard);
        etBigFontRgb.setOnClickListener(showRgbKeyboard);
        cbBigClickThrough.setChecked(AppConfig.bigTimerClickThrough(this));
        bindMenuCheckBox(cbBigClickThrough, new MenuToggle() {
            @Override
            public void set(boolean value) {
                AppConfig.setBigTimerClickThrough(MainActivity.this, value);
            }
        });
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("浮窗倒计时")
                .setView(content)
                .setPositiveButton("关闭", null)
                .create();
        dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                sbBigAlpha = null;
                sbBigScale = null;
                tvBigAlphaValue = null;
                tvBigScaleValue = null;
                llBigBgPalette = null;
                llBigFontPalette = null;
                etBigBgRgb = null;
                etBigFontRgb = null;
                cbBigClickThrough = null;
            }
        });
        dialog.show();
    }

    private void openPopupSettingsDialog() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_settings_popup, null);
        sbPopupScale = (SeekBar) content.findViewById(R.id.sb_popup_scale);
        sbPopupAlpha = (SeekBar) content.findViewById(R.id.sb_popup_alpha);
        tvPopupScaleValue = (TextView) content.findViewById(R.id.tv_popup_scale_value);
        tvPopupAlphaValue = (TextView) content.findViewById(R.id.tv_popup_alpha_value);
        llPopupBgPalette = (LinearLayout) content.findViewById(R.id.ll_popup_bg_palette);
        llPopupSettingsBody = (LinearLayout) content.findViewById(R.id.ll_popup_settings_body);
        llPopupPreviewHost = (LinearLayout) content.findViewById(R.id.ll_popup_preview_host);
        etPopupBgRgb = (EditText) content.findViewById(R.id.et_popup_bg_rgb);
        swPopupEnabled = (Switch) content.findViewById(R.id.sw_popup_enabled);
        swPopupEnabled.setChecked(AppConfig.popupEnabled(this));
        updatePopupSettingsBodyVisibility();
        swPopupEnabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                AppConfig.setPopupEnabled(MainActivity.this, isChecked);
                updatePopupSettingsBodyVisibility();
                refreshPopupPreview();
                notifyServiceReload();
            }
        });
        bindSeekBar(sbPopupScale, tvPopupScaleValue,
                AppConfig.POPUP_SCALE_MIN, AppConfig.POPUP_SCALE_MAX,
                AppConfig.popupScalePercent(this), new IntSetter() {
                    @Override
                    public void set(int value) {
                        AppConfig.setPopupScalePercent(MainActivity.this, value);
                        refreshPopupPreview();
                    }
                });
        bindSeekBar(sbPopupAlpha, tvPopupAlphaValue,
                AppConfig.POPUP_ALPHA_MIN, AppConfig.POPUP_ALPHA_MAX,
                AppConfig.popupAlphaPercent(this), new IntSetter() {
                    @Override
                    public void set(int value) {
                        AppConfig.setPopupAlphaPercent(MainActivity.this, value);
                        refreshPopupPreview();
                    }
                });
        buildPopupBgPalette();
        syncPopupRgbInput();
        refreshPopupPreview();
        content.findViewById(R.id.btn_apply_popup_bg_rgb).setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        applyPopupBgRgb();
                    }
                });
        etPopupBgRgb.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    applyPopupBgRgb();
                    return true;
                }
                return false;
            }
        });
        etPopupBgRgb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InputMethodManager imm =
                        (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        });
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("弹窗设置")
                .setView(content)
                .setPositiveButton("关闭", null)
                .create();
        dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                sbPopupScale = null;
                sbPopupAlpha = null;
                tvPopupScaleValue = null;
                tvPopupAlphaValue = null;
                llPopupBgPalette = null;
                llPopupSettingsBody = null;
                llPopupPreviewHost = null;
                etPopupBgRgb = null;
                swPopupEnabled = null;
                TimerService.setPopupRefreshPaused(false);
            }
        });
        TimerService.setPopupRefreshPaused(true);
        showLanDialog(dialog);
    }

    private void updatePopupSettingsBodyVisibility() {
        if (llPopupSettingsBody != null) {
            llPopupSettingsBody.setVisibility(
                    AppConfig.popupEnabled(this) ? View.VISIBLE : View.GONE);
        }
    }

    private void refreshPopupPreview() {
        if (llPopupPreviewHost == null) {
            return;
        }
        llPopupPreviewHost.removeAllViews();
        if (!AppConfig.popupEnabled(this)) {
            return;
        }
        float ps = AppConfig.popupScalePercent(this) / 100f;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(AppConfig.popupBackgroundColor(this));
        shape.setCornerRadius(dp(9f * ps));
        shape.setStroke(dp(1), 0xFF3A4656);
        card.setBackground(shape);
        int pad = dp(9f * ps);
        card.setPadding(pad, dp(3f * ps), pad, dp(3f * ps));
        card.setAlpha(AppConfig.popupAlphaPercent(this) / 100f);

        TextView title = previewText("1 项物料即将报废", 12.5f * ps, 0xFFFFC107);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);
        TextView hint = previewText("点「已废弃」后不再提醒；点「我知道了」5 分钟后再提醒",
                8.5f * ps, 0xFFAEB8C2);
        hint.setPadding(0, dp(1f * ps), 0, dp(2f * ps));
        card.addView(hint);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(1.5f * ps), 0, dp(1.5f * ps));
        row.addView(previewText("●", 9f * ps, 0xFFEF5350));
        TextView name = previewText("示例物料", 12f * ps, 0xFFF2F5F8);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.leftMargin = dp(1.5f * ps);
        row.addView(name, nameLp);
        TextView right = previewText("12:30 · 剩 10 分", 9.5f * ps, 0xFFEF5350);
        right.setSingleLine(true);
        row.addView(right);
        TextView warnIcon = previewText("⚠", 9f * ps, 0xFFFFC107);
        warnIcon.setPadding(dp(1f * ps), 0, 0, 0);
        row.addView(warnIcon);
        card.addView(row);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        buttonsLp.topMargin = dp(3f * ps);
        card.addView(buttons, buttonsLp);
        TextView ack = previewButton("我知道了", 11.5f * ps, 0xFFE6EDF3,
                0xFF2C3744, 5f * ps, 3.5f * ps, 6f * ps);
        LinearLayout.LayoutParams ackLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ackLp.rightMargin = dp(1.5f * ps);
        buttons.addView(ack, ackLp);
        TextView discard = previewButton("已废弃", 11.5f * ps, Color.WHITE,
                getResources().getColor(R.color.danger), 5f * ps, 3.5f * ps, 6f * ps);
        LinearLayout.LayoutParams discardLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        discardLp.leftMargin = dp(1.5f * ps);
        buttons.addView(discard, discardLp);

        int width = Math.min(dp(220f * ps),
                getResources().getDisplayMetrics().widthPixels - dp(160));
        llPopupPreviewHost.addView(card,
                new LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private TextView previewText(String text, float sizeSp, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setLineSpacing(0f, 1.12f);
        return view;
    }

    private TextView previewButton(String label, float sizeSp, int textColor, int bgColor,
                                   float padH, float padV, float radius) {
        TextView button = previewText(label, sizeSp, textColor);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(android.view.Gravity.CENTER);
        button.setPadding(dp(padH), dp(padV), dp(padH), dp(padV));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(bgColor);
        shape.setCornerRadius(dp(radius));
        button.setBackground(shape);
        return button;
    }

    private void syncPopupRgbInput() {
        if (etPopupBgRgb != null) {
            etPopupBgRgb.setText(rgbText(AppConfig.popupBackgroundColor(this)));
        }
    }

    private void applyPopupBgRgb() {
        EditText field = etPopupBgRgb;
        if (field == null) {
            return;
        }
        if (field.getText().toString().trim().isEmpty()) {
            field.setError(null);
            return;
        }
        Integer color = parseRgbInput(field.getText().toString());
        if (color == null) {
            field.setError("请输入 R,G,B（0—255），例如 30,37,48");
            return;
        }
        field.setError(null);
        AppConfig.setPopupBackgroundColor(this, color);
        notifyServiceReload();
        buildPopupBgPalette();
        syncPopupRgbInput();
        refreshPopupPreview();
    }

    private void buildPopupBgPalette() {
        if (llPopupBgPalette == null) {
            return;
        }
        llPopupBgPalette.removeAllViews();
        int selected = AppConfig.popupBackgroundColor(this);
        for (final int color : POPUP_BG_PALETTE) {
            View swatch = new View(this);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(color);
            shape.setCornerRadius(dp(5));
            shape.setStroke(color == selected ? dp(3) : dp(1),
                    color == selected ? getResources().getColor(R.color.primary) : 0x33000000);
            swatch.setBackground(shape);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(30), 1f);
            if (llPopupBgPalette.getChildCount() > 0) {
                lp.leftMargin = dp(4);
            }
            swatch.setLayoutParams(lp);
            swatch.setContentDescription("选择弹窗背景颜色");
            swatch.setClickable(true);
            swatch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AppConfig.setPopupBackgroundColor(MainActivity.this, color);
                    notifyServiceReload();
                    buildPopupBgPalette();
                    syncPopupRgbInput();
                    refreshPopupPreview();
                }
            });
            llPopupBgPalette.addView(swatch);
        }
    }

    private TextView.OnEditorActionListener rgbEditorAction(final boolean background) {
        return new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    applyBigRgbColor(background);
                    return true;
                }
                return false;
            }
        };
    }

    private void syncBigRgbInputs() {
        if (etBigBgRgb != null) {
            etBigBgRgb.setText(rgbText(AppConfig.bigTimerBackgroundColor(this)));
        }
        if (etBigFontRgb != null) {
            etBigFontRgb.setText(rgbText(AppConfig.bigTimerFontColor(this)));
        }
    }

    private String rgbText(int color) {
        return Color.red(color) + "," + Color.green(color) + "," + Color.blue(color);
    }

    private void applyBigRgbColor(boolean background) {
        EditText field = background ? etBigBgRgb : etBigFontRgb;
        if (field == null) {
            return;
        }
        Integer color = parseRgbInput(field.getText().toString());
        if (field.getText().toString().trim().isEmpty()) {
            field.setError(null);
            return;
        }
        if (color == null) {
            field.setError("请输入 R,G,B（0—255），例如 11,61,54");
            return;
        }
        field.setError(null);
        if (background) {
            AppConfig.setBigTimerBackgroundColor(this, color);
        } else {
            AppConfig.setBigTimerFontColor(this, color);
        }
        notifyServiceReload();
        buildBigTimerPalettes();
        syncBigRgbInputs();
    }

    private Integer parseRgbInput(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim().toLowerCase(Locale.ROOT)
                .replace("rgb", "")
                .replace("(", " ")
                .replace(")", " ")
                .replace('，', ',')
                .replace('；', ',')
                .replace(';', ',')
                .replace('、', ',');
        if (text.startsWith("#")) {
            String hex = text.substring(1).trim();
            if (!hex.matches("[0-9a-f]{6}")) {
                return null;
            }
            return Color.parseColor("#" + hex);
        }
        String[] parts = text.trim().split("[,\\s]+");
        if (parts.length != 3) {
            return null;
        }
        try {
            int red = Integer.parseInt(parts[0]);
            int green = Integer.parseInt(parts[1]);
            int blue = Integer.parseInt(parts[2]);
            if (red < 0 || red > 255 || green < 0 || green > 255
                    || blue < 0 || blue > 255) {
                return null;
            }
            return Color.rgb(red, green, blue);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void buildBigTimerPalettes() {
        llBigBgPalette.removeAllViews();
        int selectedBg = AppConfig.bigTimerBackgroundColor(this);
        for (final int color : BIG_BG_PALETTE) {
            addPaletteSwatch(llBigBgPalette, color, color == selectedBg,
                    new IntSetter() {
                        @Override
                        public void set(int value) {
                            AppConfig.setBigTimerBackgroundColor(MainActivity.this, value);
                        }
                    });
        }
        llBigFontPalette.removeAllViews();
        int selectedFont = AppConfig.bigTimerFontColor(this);
        for (final int color : BIG_FONT_PALETTE) {
            addPaletteSwatch(llBigFontPalette, color, color == selectedFont,
                    new IntSetter() {
                        @Override
                        public void set(int value) {
                            AppConfig.setBigTimerFontColor(MainActivity.this, value);
                        }
                    });
        }
    }

    private void addPaletteSwatch(LinearLayout parent, final int color,
                                  boolean selected, final IntSetter setter) {
        View swatch = new View(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(5));
        shape.setStroke(selected ? dp(3) : dp(1),
                selected ? getResources().getColor(R.color.primary) : 0x33000000);
        swatch.setBackground(shape);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(30), 1f);
        if (parent.getChildCount() > 0) {
            lp.leftMargin = dp(4);
        }
        swatch.setLayoutParams(lp);
        swatch.setContentDescription("选择颜色");
        swatch.setClickable(true);
        swatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setter.set(color);
                notifyServiceReload();
                buildBigTimerPalettes();
                syncBigRgbInputs();
            }
        });
        parent.addView(swatch);
    }

    private interface MenuToggle {
        void set(boolean value);
    }

    private interface IntSetter {
        void set(int value);
    }

    private void bindMenuCheckBox(final CheckBox box, final MenuToggle setter) {
        box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (suppressListeners) {
                    return;
                }
                setter.set(isChecked);
                notifyServiceReload();
            }
        });
    }

    private void bindSeekBar(SeekBar bar, final TextView valueView, final int min, final int max,
                             int current, final IntSetter setter) {
        bar.setMax(max - min);
        bar.setProgress(Math.max(0, Math.min(max - min, current - min)));
        valueView.setText(current + "%");
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int value = min + progress;
                valueView.setText(value + "%");
                if (fromUser) {
                    setter.set(value);
                    notifyServiceReload();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void bindCountSeekBar(SeekBar bar, final TextView valueView, final int min,
                                  final int max, int current, final IntSetter setter) {
        bar.setMax(max - min);
        bar.setProgress(Math.max(0, Math.min(max - min, current - min)));
        valueView.setText(promptRepeatLabel(current));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int value = min + progress;
                valueView.setText(promptRepeatLabel(value));
                if (fromUser) {
                    setter.set(value);
                    notifyServiceReload();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void applyBallHideSeconds() {
        if (etBallHideSeconds == null) {
            return;
        }
        String raw = etBallHideSeconds.getText().toString().trim();
        int seconds;
        try {
            seconds = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            etBallHideSeconds.setError("请输入 1—3600 秒的整数");
            return;
        }
        if (seconds < AppConfig.BALL_HIDE_SECONDS_MIN
                || seconds > AppConfig.BALL_HIDE_SECONDS_MAX) {
            etBallHideSeconds.setError("请输入 1—3600 秒的整数");
            return;
        }
        etBallHideSeconds.setError(null);
        AppConfig.setBallHideSeconds(this, seconds);
        etBallHideSeconds.setText(String.valueOf(seconds));
        notifyServiceReload();
    }

    private String promptRepeatLabel(int value) {
        return value == 0 ? "无限循环" : value + " 次";
    }

    private void syncSettingsToUi() {
        suppressListeners = true;
        swBatch.setChecked(AppConfig.batchEnabled(this));
        swTaskPin.setChecked(AppConfig.taskPanelPinned(this));
        swLan.setChecked(AppConfig.lanEnabled(this));
        if (swLanSettingsReceive != null) {
            swLanSettingsReceive.setChecked(AppConfig.lanSettingsReceiveEnabled(this));
        }
        if (etLanHeartbeat != null) {
            etLanHeartbeat.setText(String.valueOf(AppConfig.lanHeartbeatSeconds(this)));
        }
        suppressListeners = false;
    }

    private void notifyServiceReload() {
        handler.removeCallbacks(reloadRunnable);
        handler.postDelayed(reloadRunnable, 70L);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (settingsChangedWhilePaused) {
            settingsChangedWhilePaused = false;
            recreate();
            return;
        }
        syncSettingsToUi();
        refreshTeaList();
        updateBallUi();
        updateLanStatus();
        updateBatchSummary();
        handler.removeCallbacks(statusTicker);
        handler.postDelayed(statusTicker, 600L);
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        // recreate() after a LAN settings apply would otherwise restore the old
        // switch states and let their listeners write the stale values back over
        // the just-applied settings.
        suppressListeners = true;
        try {
            super.onRestoreInstanceState(savedInstanceState);
        } finally {
            suppressListeners = false;
        }
        syncSettingsToUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        handler.removeCallbacks(statusTicker);
    }

    @Override
    protected void onDestroy() {
        TimerService.setPopupRefreshPaused(false);
        handler.removeCallbacks(reloadRunnable);
        handler.removeCallbacks(statusTicker);
        handler.removeCallbacks(lanDialogRefreshRunnable);
        if (settingsAppliedReceiverRegistered) {
            unregisterReceiver(settingsAppliedReceiver);
            settingsAppliedReceiverRegistered = false;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // Overlay permission and service
    // ------------------------------------------------------------------

    private boolean canDrawOverlays() {
        if (Build.VERSION.SDK_INT >= 23) {
            return Settings.canDrawOverlays(this);
        }
        return true;
    }

    private void enableBall() {
        if (!canDrawOverlays()) {
            requestOverlayPermission();
            return;
        }
        TimerService.start(this);
        requestNotificationPermissionIfNeeded();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                updateBallUi();
            }
        }, 350L);
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivityForResult(intent, REQUEST_OVERLAY);
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignored) {
        }
        Toast.makeText(this, "请为本应用开启「显示在其他应用上层」权限", Toast.LENGTH_LONG).show();
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_OVERLAY) {
            if (canDrawOverlays()) {
                enableBall();
            } else {
                Toast.makeText(this, "未获得悬浮窗权限，悬浮球无法显示", Toast.LENGTH_SHORT).show();
                updateBallUi();
            }
        }
    }

    private void updateBallUi() {
        boolean running = TimerService.isRunning();
        tvBallState.setText(running ? "运行中" : "已关闭");
        tvBallState.setTextColor(getResources().getColor(
                running ? R.color.primary : R.color.muted));
        btnToggleBall.setText(running ? "关闭悬浮球" : "开启悬浮球");
        btnResetPosition.setVisibility(running ? View.VISIBLE : View.GONE);
        if (!canDrawOverlays()) {
            tvOverlayHint.setText("尚未授予「显示在其他应用上层」权限；点「开启悬浮球」后按提示授权。");
        } else if (running) {
            tvOverlayHint.setText("悬浮球已开启：单击打开菜单，双击临时隐藏，长按 2 秒退出，拖动球可移动。关闭后计时记录保留，重新开启会恢复。");
        } else {
            tvOverlayHint.setText("已关闭。开启后屏幕右侧会出现可拖动的悬浮球；之前未处理的计时会恢复。");
        }
    }

    private void updateLanStatus() {
        if (llLanActions != null) {
            llLanActions.setVisibility(AppConfig.lanEnabled(this) ? View.VISIBLE : View.GONE);
        }
        if (!AppConfig.lanEnabled(this)) {
            tvLanStatus.setText("未开启：每台设备各自独立使用。");
        } else if (!TimerService.isRunning()) {
            tvLanStatus.setText("已开启 · 先开启悬浮球，局域网同步才会开始");
        } else {
            int peers = TimerService.peerCount();
            if (peers > 0) {
                tvLanStatus.setText("已开启 · 已发现 " + peers + " 台设备，自动同步中");
            } else {
                tvLanStatus.setText("已开启 · 正在搜索同一 Wi-Fi 下的设备…");
            }
        }
        int heartbeat = AppConfig.lanHeartbeatSeconds(this);
        if (tvLanHeartbeatHint != null) {
            tvLanHeartbeatHint.setText("当前 " + heartbeat
                    + " 秒（默认 60）。该延迟越低，检查到其他设备的概率越大，延迟越高越节省带宽。"
                    + "当设备连续 3 个活动检查周期检查不到数据包时将会标记离线。");
        }
        refreshLanSettingsDialogLists(false);
    }

    private String shortDeviceId(String id) {
        if (id == null) {
            return "";
        }
        return id.length() <= 4 ? id : id.substring(id.length() - 4);
    }

    private String lanPeerLabel(LanMesh.PeerInfo peer) {
        String name = peer.name == null ? "" : peer.name.trim();
        if (name.isEmpty()) {
            name = "未知设备";
        }
        StringBuilder label = new StringBuilder(name);
        label.append(" · ").append(shortDeviceId(peer.id));
        if (peer.mac != null && !peer.mac.isEmpty()) {
            label.append(" · ").append(peer.mac);
        }
        return label.toString();
    }

    private boolean requireLanManualActions() {
        if (!AppConfig.lanEnabled(this)) {
            Toast.makeText(this, "请先开启局域网同步", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (!TimerService.isRunning()) {
            Toast.makeText(this, "请先开启悬浮球，局域网同步才会开始",
                    Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    private void requestImmediateLanStateSync() {
        if (!requireLanManualActions()) {
            return;
        }
        if (!TimerService.requestImmediateStateSync()) {
            Toast.makeText(this, "当前没有可用的广播网络，或同步服务正在启动",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "已发出同步请求，正在等待其他设备回应",
                Toast.LENGTH_SHORT).show();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!resumed) {
                    return;
                }
                int responses = TimerService.immediateStateSyncResponses();
                Toast.makeText(MainActivity.this, responses > 0
                                ? "已收到 " + responses + " 台设备回应"
                                : "暂未收到回应，请确认双方在同一 Wi-Fi 且已开启同步",
                        Toast.LENGTH_LONG).show();
            }
        }, 2400L);
    }

    private void openLanSyncSettingsDialog() {
        if (!AppConfig.lanEnabled(this)) {
            return;
        }
        View content = LayoutInflater.from(this)
                .inflate(R.layout.dialog_settings_lan_sync, null);
        etLanHeartbeat = (EditText) content.findViewById(R.id.et_lan_heartbeat);
        btnApplyLanHeartbeat = (TextView) content.findViewById(R.id.btn_apply_lan_heartbeat);
        tvLanHeartbeatHint = (TextView) content.findViewById(R.id.tv_lan_heartbeat_hint);
        swLanSettingsReceive = (Switch) content.findViewById(R.id.sw_lan_settings_receive);
        btnLanSettingsSend = (TextView) content.findViewById(R.id.btn_lan_settings_send);
        llLanActiveDevices = (LinearLayout) content.findViewById(R.id.ll_lan_active_devices);
        llLanBlacklistDevices = (LinearLayout) content.findViewById(R.id.ll_lan_blacklist_devices);
        tvLanActiveEmpty = (TextView) content.findViewById(R.id.tv_lan_active_empty);
        tvLanBlacklistEmpty = (TextView) content.findViewById(R.id.tv_lan_blacklist_empty);

        etLanHeartbeat.setText(String.valueOf(AppConfig.lanHeartbeatSeconds(this)));
        swLanSettingsReceive.setChecked(AppConfig.lanSettingsReceiveEnabled(this));
        swLanSettingsReceive.setOnCheckedChangeListener(
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        AppConfig.setLanSettingsReceiveEnabled(MainActivity.this, isChecked);
                        notifyServiceReload();
                    }
                });
        btnApplyLanHeartbeat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyLanHeartbeatInput();
            }
        });
        lanSelectedTargetIds.clear();
        lanListsSignature = "";
        btnLanSettingsSend.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!TimerService.isRunning()) {
                    Toast.makeText(MainActivity.this,
                            "请先开启悬浮球，局域网同步才会开始",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                List<String> selected = new ArrayList<>();
                for (LanMesh.PeerInfo peer : TimerService.lanPeerInfos()) {
                    if (lanSelectedTargetIds.contains(peer.id)) {
                        selected.add(peer.id);
                    }
                }
                if (selected.isEmpty()) {
                    Toast.makeText(MainActivity.this,
                            "请先勾选至少一台活动设备", Toast.LENGTH_SHORT).show();
                    return;
                }
                openSettingsSyncCategoryDialog(selected);
            }
        });
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("同步设置")
                .setView(content)
                .setPositiveButton("关闭", null)
                .create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                clearLanSyncDialogFields();
            }
        });
        showLanDialog(dialog);
        updateLanStatus();
        refreshLanSettingsDialogLists(true);
        handler.removeCallbacks(lanDialogRefreshRunnable);
        handler.postDelayed(lanDialogRefreshRunnable, 1000L);
    }

    private void clearLanSyncDialogFields() {
        handler.removeCallbacks(lanDialogRefreshRunnable);
        etLanHeartbeat = null;
        btnApplyLanHeartbeat = null;
        tvLanHeartbeatHint = null;
        swLanSettingsReceive = null;
        btnLanSettingsSend = null;
        llLanActiveDevices = null;
        llLanBlacklistDevices = null;
        tvLanActiveEmpty = null;
        tvLanBlacklistEmpty = null;
        lanSelectedTargetIds.clear();
        lanListsSignature = "";
    }

    private void refreshLanSettingsDialogLists(boolean force) {
        if (llLanActiveDevices == null || llLanBlacklistDevices == null
                || tvLanActiveEmpty == null || tvLanBlacklistEmpty == null) {
            return;
        }
        List<LanMesh.PeerInfo> peers = TimerService.lanPeerInfos();
        List<AppConfig.BlockedLanDevice> blocked = AppConfig.blockedLanDevices(this);
        StringBuilder signature = new StringBuilder();
        for (LanMesh.PeerInfo peer : peers) {
            signature.append('a').append(peer.id).append('|')
                    .append(peer.name).append('|').append(peer.mac).append(';');
        }
        for (AppConfig.BlockedLanDevice device : blocked) {
            signature.append('b').append(device.id).append('|')
                    .append(device.name).append('|').append(device.mac).append(';');
        }
        if (!force && signature.toString().equals(lanListsSignature)) {
            return;
        }
        lanListsSignature = signature.toString();
        Set<String> onlineIds = new HashSet<>();
        for (LanMesh.PeerInfo peer : peers) {
            onlineIds.add(peer.id);
        }
        lanSelectedTargetIds.retainAll(onlineIds);

        llLanActiveDevices.removeAllViews();
        for (final LanMesh.PeerInfo peer : peers) {
            CheckBox check = new CheckBox(this);
            check.setText(lanPeerLabel(peer));
            check.setTextSize(14f);
            check.setTextColor(getResources().getColor(R.color.ink));
            check.setChecked(lanSelectedTargetIds.contains(peer.id));
            check.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    if (isChecked) {
                        lanSelectedTargetIds.add(peer.id);
                    } else {
                        lanSelectedTargetIds.remove(peer.id);
                    }
                }
            });
            llLanActiveDevices.addView(check);
        }
        tvLanActiveEmpty.setVisibility(peers.isEmpty() ? View.VISIBLE : View.GONE);
        llLanActiveDevices.setVisibility(peers.isEmpty() ? View.GONE : View.VISIBLE);

        llLanBlacklistDevices.removeAllViews();
        for (final AppConfig.BlockedLanDevice device : blocked) {
            TextView row = new TextView(this);
            row.setText(blockedLanDeviceLabel(device) + "\n点击移出局域网黑名单");
            row.setTextSize(13f);
            row.setTextColor(getResources().getColor(R.color.primary));
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            row.setBackgroundResource(R.drawable.bg_row);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(6);
            row.setLayoutParams(rowLp);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AppConfig.unblockLanSettingsDevice(MainActivity.this, device.id);
                    updateLanStatus();
                    Toast.makeText(MainActivity.this,
                            "已移出局域网黑名单：" + blockedLanDeviceLabel(device),
                            Toast.LENGTH_SHORT).show();
                }
            });
            llLanBlacklistDevices.addView(row);
        }
        tvLanBlacklistEmpty.setVisibility(blocked.isEmpty() ? View.VISIBLE : View.GONE);
        llLanBlacklistDevices.setVisibility(blocked.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void openSettingsSyncCategoryDialog(final List<String> targetIds) {
        final boolean[] checked = new boolean[LanSettingsSync.CATEGORY_IDS.length];
        final String[] targets = targetIds.toArray(new String[targetIds.size()]);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("同步设置 · 选择大类（" + targets.length + " 台设备）")
                .setMultiChoiceItems(LanSettingsSync.CATEGORY_LABELS, checked,
                        new DialogInterface.OnMultiChoiceClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which,
                                                boolean isChecked) {
                                checked[which] = isChecked;
                            }
                        })
                .setNegativeButton("取消", null)
                .setPositiveButton("发送同步请求",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                List<String> selected = new java.util.ArrayList<>();
                                for (int i = 0; i < checked.length; i++) {
                                    if (checked[i]) {
                                        selected.add(LanSettingsSync.CATEGORY_IDS[i]);
                                    }
                                }
                                if (selected.isEmpty()) {
                                    Toast.makeText(MainActivity.this,
                                            "请至少选择一个设置大类",
                                            Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                String[] categories =
                                        selected.toArray(new String[selected.size()]);
                                TimerService.requestLanSettingsSync(targets, categories);
                            }
                        })
                .create();
        showLanDialog(dialog);
    }

    private String blockedLanDeviceLabel(AppConfig.BlockedLanDevice device) {
        String name = device.name == null || device.name.trim().isEmpty()
                ? "未知设备" : device.name.trim();
        StringBuilder label = new StringBuilder(name);
        label.append(" · ").append(shortDeviceId(device.id));
        if (device.mac != null && !device.mac.isEmpty()) {
            label.append(" · ").append(device.mac);
        }
        return label.toString();
    }

    /**
     * The floating task panel is a service overlay above ordinary activity
     * dialogs. When overlay permission is available, put our LAN dialogs in
     * the same overlay layer so the task panel cannot cover their choices.
     */
    private void showLanDialog(AlertDialog dialog) {
        if (dialog == null) {
            return;
        }
        if (canDrawOverlays()) {
            try {
                dialog.getWindow().setType(Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE);
            } catch (Throwable ignored) {
            }
        }
        try {
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        } catch (Throwable ignored) {
        }
        dialog.show();
    }

    private void applyLanHeartbeatInput() {
        String raw = etLanHeartbeat.getText().toString().trim();
        int seconds;
        try {
            seconds = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            etLanHeartbeat.setError("请输入 1—3600 秒的整数");
            return;
        }
        if (seconds < AppConfig.LAN_HEARTBEAT_SECONDS_MIN
                || seconds > AppConfig.LAN_HEARTBEAT_SECONDS_MAX) {
            etLanHeartbeat.setError("请输入 1—3600 秒的整数");
            return;
        }
        etLanHeartbeat.setError(null);
        AppConfig.setLanHeartbeatSeconds(this, seconds);
        etLanHeartbeat.setText(String.valueOf(seconds));
        notifyServiceReload();
        updateLanStatus();
        Toast.makeText(this, "活动检查已设为 " + seconds + " 秒",
                Toast.LENGTH_SHORT).show();
    }

    private void updateBatchSummary() {
        int count = TimerService.activeBatchCount(this);
        tvBatchSummary.setText(count == 0
                ? "当前没有进行中的报废提醒"
                : "当前进行中的报废提醒：" + count + " 条");
    }

    // ------------------------------------------------------------------
    // Tea catalog
    // ------------------------------------------------------------------

    private void refreshTeaList() {
        if (llTeas == null) {
            return;
        }
        llTeas.removeAllViews();
        List<TeaType> teas = TeaStore.load(this);
        if (teas.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有物料。点下方按钮添加第一种物料。");
            empty.setTextSize(13f);
            empty.setTextColor(getResources().getColor(R.color.muted));
            empty.setPadding(dp(4), dp(10), dp(4), dp(10));
            llTeas.addView(empty);
            return;
        }
        for (final TeaType tea : teas) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_row);
            row.setPadding(dp(12), dp(9), dp(8), dp(9));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(6);
            row.setLayoutParams(rowLp);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            TextView name = new TextView(this);
            name.setText(tea.name);
            name.setTextSize(15f);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(getResources().getColor(R.color.ink));
            TextView detail = new TextView(this);
            String brewText = tea.brewMinutes == 0
                    ? "不需要预制" : "预制 " + tea.brewMinutes + " 分钟";
            detail.setText(brewText + " · 倒计时提醒 " + shortMinutes(tea.keepMinutes));
            detail.setTextSize(12f);
            detail.setTextColor(getResources().getColor(R.color.muted));
            detail.setPadding(0, dp(2), 0, 0);
            info.addView(name);
            info.addView(detail);
            row.addView(info, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            CheckBox menuCheck = new CheckBox(this);
            menuCheck.setText("一级菜单");
            menuCheck.setTextSize(11.5f);
            menuCheck.setChecked(tea.showInMenu);
            menuCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    List<TeaType> updated = TeaStore.load(MainActivity.this);
                    for (TeaType item : updated) {
                        if (item.id.equals(tea.id)) {
                            item.showInMenu = isChecked;
                            break;
                        }
                    }
                    TeaStore.save(MainActivity.this, updated);
                    notifyServiceReload();
                }
            });
            row.addView(menuCheck);

            TextView edit = new TextView(this);
            edit.setText("编辑");
            edit.setTextSize(13f);
            edit.setTextColor(getResources().getColor(R.color.primary));
            edit.setTypeface(Typeface.DEFAULT_BOLD);
            edit.setGravity(android.view.Gravity.CENTER);
            edit.setPadding(dp(12), dp(10), dp(12), dp(10));
            edit.setBackgroundResource(R.drawable.bg_button_secondary);
            edit.setClickable(true);
            row.addView(edit);
            edit.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showTeaDialog(tea);
                }
            });
            llTeas.addView(row);
        }
    }

    private void showTeaDialog(final TeaType existing) {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_tea, null);
        final EditText nameEdit = (EditText) content.findViewById(R.id.et_tea_name);
        final EditText brewEdit = (EditText) content.findViewById(R.id.et_tea_brew);
        final EditText keepEdit = (EditText) content.findViewById(R.id.et_tea_keep);
        if (existing != null) {
            nameEdit.setText(existing.name);
            brewEdit.setText(String.valueOf(existing.brewMinutes));
            keepEdit.setText(String.valueOf(existing.keepMinutes));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "添加物料" : "编辑物料")
                .setView(content)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null);
        if (existing != null) {
            builder.setNeutralButton("删除", null);
        }
        final AlertDialog dialog = builder.create();
        dialog.show();
        try {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        } catch (Throwable ignored) {
        }
        keepEdit.setImeOptions(EditorInfo.IME_ACTION_DONE);
        keepEdit.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    return true;
                }
                return false;
            }
        });
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String name = nameEdit.getText().toString().trim();
                        if (name.length() == 0 || name.length() > 16) {
                            nameEdit.setError("请输入 1—16 个字的物料名称");
                            return;
                        }
                        int brew = parseMinutes(brewEdit);
                        if (brew < 0 || brew > 1440) {
                            brewEdit.setError("请输入 0—1440 的分钟数（0=不需要预制）");
                            return;
                        }
                        int keep = parseMinutes(keepEdit);
                        if (keep < 1 || keep > 1440) {
                            keepEdit.setError("请输入 1—1440 的分钟数");
                            return;
                        }
                        for (TeaType other : TeaStore.load(MainActivity.this)) {
                            if (!other.id.equals(existing != null ? existing.id : "")
                                    && other.name.equalsIgnoreCase(name)) {
                                nameEdit.setError("已经有同名物料");
                                return;
                            }
                        }
                        TeaType tea = new TeaType(existing != null ? existing.id : TeaStore.newId(),
                                name, brew, keep,
                                existing != null ? existing.showInMenu : true);
                        TeaStore.upsert(MainActivity.this, tea);
                        dialog.dismiss();
                        refreshTeaList();
                        notifyServiceReload();
                        Toast.makeText(MainActivity.this, "物料已保存", Toast.LENGTH_SHORT).show();
                    }
                });
        if (existing != null) {
            dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            confirmDeleteTea(existing, dialog);
                        }
                    });
        }
    }

    private void confirmDeleteTea(final TeaType existing, final AlertDialog editDialog) {
        new AlertDialog.Builder(this)
                .setTitle("删除物料")
                .setMessage("删除「" + existing.name + "」？已开始的计时和报废提醒不会受影响。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        TeaStore.remove(MainActivity.this, existing.id);
                        editDialog.dismiss();
                        refreshTeaList();
                        notifyServiceReload();
                        Toast.makeText(MainActivity.this, "已删除物料", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private int parseMinutes(EditText field) {
        try {
            return Integer.parseInt(field.getText().toString().trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private String shortMinutes(int minutes) {
        if (minutes >= 60) {
            int h = minutes / 60;
            int m = minutes % 60;
            return m == 0 ? h + " 小时" : h + " 小时 " + m + " 分钟";
        }
        return minutes + " 分钟";
    }

    // ------------------------------------------------------------------
    // Expiry reminders
    // ------------------------------------------------------------------

    private void buildLeadOptions() {
        llLead.removeAllViews();
        boolean enabled = AppConfig.batchEnabled(this);
        int current = AppConfig.leadMinutes(this);
        boolean customSelected = true;
        for (int i = 0; i < AppConfig.LEAD_OPTIONS.length - 1; i++) {
            if (AppConfig.LEAD_OPTIONS[i] == current) {
                customSelected = false;
                break;
            }
        }
        int count = AppConfig.LEAD_OPTIONS.length;
        for (int i = 0; i < count; i++) {
            final boolean isCustom = i == count - 1;
            final int option = isCustom ? 0 : AppConfig.LEAD_OPTIONS[i];
            boolean selected = isCustom ? customSelected : option == current;
            TextView view = new TextView(this);
            view.setText(isCustom
                    ? (customSelected ? current + " 分" : "自定义")
                    : option + " 分");
            view.setTextSize(12f);
            view.setGravity(android.view.Gravity.CENTER);
            view.setPadding(0, dp(8), 0, dp(8));
            view.setTextColor(selected
                    ? 0xFFFFFFFF : getResources().getColor(R.color.primary));
            view.setBackgroundResource(selected
                    ? R.drawable.bg_option_selected : R.drawable.bg_option_normal);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < count - 1) {
                lp.rightMargin = dp(4);
            }
            view.setLayoutParams(lp);
            view.setEnabled(enabled);
            view.setAlpha(enabled ? 1f : 0.45f);
            view.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!AppConfig.batchEnabled(MainActivity.this)) {
                        return;
                    }
                    if (isCustom) {
                        showLeadMinutesDialog();
                    } else {
                        AppConfig.setLeadMinutes(MainActivity.this, option);
                        buildLeadOptions();
                        Toast.makeText(MainActivity.this,
                                "提前提醒设为 " + option + " 分钟（对新创建的提醒生效）",
                                Toast.LENGTH_SHORT).show();
                    }
                }
            });
            llLead.addView(view);
        }
    }

    private void showLeadMinutesDialog() {
        int current = AppConfig.leadMinutes(this);
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
        input.setHint("1—99");
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        input.setText(String.valueOf(current));
        input.setSelection(input.length());
        input.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(android.view.Gravity.CENTER_VERTICAL);
        wrap.setPadding(dp(22), dp(4), dp(22), 0);
        wrap.addView(input, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView unit = new TextView(this);
        unit.setText("分钟");
        unit.setTextSize(14f);
        unit.setTextColor(getResources().getColor(R.color.muted));
        unit.setPadding(dp(8), 0, 0, 0);
        wrap.addView(unit);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("提前提醒时间")
                .setMessage("报废提醒到期前提前多少分钟开始提醒，请输入 1—99 的整数。")
                .setView(wrap)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", null)
                .create();
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    return true;
                }
                return false;
            }
        });
        dialog.show();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String raw = input.getText().toString().trim();
                        int minutes;
                        try {
                            minutes = Integer.parseInt(raw);
                        } catch (NumberFormatException e) {
                            input.setError("请输入 1—99 的整数");
                            return;
                        }
                        if (minutes < AppConfig.LEAD_MINUTES_MIN
                                || minutes > AppConfig.LEAD_MINUTES_MAX) {
                            input.setError("请输入 1—99 的整数");
                            return;
                        }
                        AppConfig.setLeadMinutes(MainActivity.this, minutes);
                        dialog.dismiss();
                        buildLeadOptions();
                        Toast.makeText(MainActivity.this,
                                "提前提醒设为 " + minutes + " 分钟（对新创建的提醒生效）",
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    // ------------------------------------------------------------------
    // Misc
    // ------------------------------------------------------------------

    private String versionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Throwable e) {
            return "";
        }
    }

    private String describeDevice() {
        String release = Build.VERSION.RELEASE == null ? "?" : Build.VERSION.RELEASE;
        return Build.MODEL + " · Android " + release + " (API " + Build.VERSION.SDK_INT + ") · v" + versionName();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
