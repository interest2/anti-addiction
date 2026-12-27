package com.book.mask.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ToggleButton;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.book.mask.challenge.common.ChallengeQuestionProvider;
import com.book.mask.config.ChallengeType;
import com.book.mask.constant.Const;
import com.book.mask.constant.QuestionConst;
import com.book.mask.personalize.AnswerOverviewRecord;
import com.book.mask.personalize.AnswerOverviewStore;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.personalize.ChallengeSettingsManager;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.personalize.ChallengeRecord;
import com.book.mask.personalize.ChallengeRecordStore;
import com.book.mask.personalize.ScheduleManager;
import com.book.mask.config.CustomApp;
import com.book.mask.floating.FloatService;
import com.book.mask.util.ArithmeticUtils.MultiplicationTier;
import com.book.mask.util.DateUtils;
import com.book.mask.R;
import com.google.android.material.slider.LabelFormatter;
import com.google.android.material.slider.Slider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * 设置对话框管理器
 * 负责处理所有设置相关的弹窗和文字内容逻辑
 */
public class SettingsDialogManager {
    private static final long LEISURE_STATE_REFRESH_INTERVAL_MS = 1_000L;
    /** 答题记录弹窗打开期间的自动刷新间隔：答新题后返回弹窗，最新记录能及时出现。 */
    private static final long ANSWER_RECORDS_REFRESH_INTERVAL_MS = 800;
    private static final int RELAXED_COOLDOWN_DETAILED_THRESHOLD_MINUTES = 30;

    private final Context context;
    private final RelaxManager relaxManager;
    private final AppSettingsManager appSettingsManager;
    private final ChallengeSettingsManager challengeSettingsManager;
    private final LeisureTimeManager leisureTimeManager;
    private final ScheduleManager scheduleManager;

    private static String[] appOptions;
    private static CustomApp[] apps; // 改为CustomApp类型

    public SettingsDialogManager(Context context, RelaxManager relaxManager) {
        this.context = context;
        this.relaxManager = relaxManager;
        this.appSettingsManager = new AppSettingsManager(context);
        this.challengeSettingsManager = new ChallengeSettingsManager(context);
        this.leisureTimeManager = new LeisureTimeManager(context);
        this.scheduleManager = new ScheduleManager(context);
        updateAppOptions(); // 动态更新APP选项
    }

    /**
     * 更新APP选项列表
     */
    private void updateAppOptions() {
        // 获取所有APP（预定义+自定义）
        java.util.List<CustomApp> allApps = CustomApp.getAllApps();
        apps = allApps.toArray(new CustomApp[0]);
        
        appOptions = new String[apps.length];
        for (int i = 0; i < apps.length; i++) {
            appOptions[i] = apps[i].getAppName();
        }
    }

    /**
     * 为指定APP显示时间设置对话框 - 支持自定义APP
     */
    public void showTimeSettingDialogForApp(CustomApp app, boolean isStrict) {
        final int[] intervals = isStrict ? 
            RelaxManager.getStrictIntervals() :
            RelaxManager.getRelaxedIntervals();
        
        String[] intervalOptions = new String[intervals.length];
        for (int i = 0; i < intervals.length; i++) {
            intervalOptions[i] = RelaxManager.getIntervalDisplayText(intervals[i]);
        }

        // 获取指定APP的当前设置
        int currentInterval = relaxManager.getAppInterval(app);
        
        int checkedItem = -1;
        for (int i = 0; i < intervals.length; i++) {
            if (intervals[i] == currentInterval) {
                checkedItem = i;
                break;
            }
        }
        
        String dialogTitle = isStrict ? "严格版" : "宽松版";
        String packageName = app.getPackageName();
        String fullTitle = dialogTitle + " - " + app.getAppName();

        android.util.Log.d("SettingsDialog", "显示时间设置对话框: " + fullTitle);
        android.util.Log.d("SettingsDialog", "APP " + packageName + " 当前时间间隔: " + currentInterval + "秒");

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
            .setSingleChoiceItems(intervalOptions, checkedItem, (dialog, which) -> {
                int selectedInterval = intervals[which];
                
                // 为指定APP设置时间间隔
                relaxManager.setAppInterval(app, selectedInterval);
                android.util.Log.d("SettingsDialog", "设置APP " + packageName + " 时间间隔为: " + selectedInterval + "秒");
                
                // 验证设置是否成功
                int verifyInterval = relaxManager.getAppInterval(app);
                android.util.Log.d("SettingsDialog", "验证APP " + packageName + " 实际保存的时间间隔: " + verifyInterval + "秒");
                
                // 检查是否是宽松版
                boolean isRelaxedMode = relaxManager.isAppRelaxedMode(app);
                android.util.Log.d("SettingsDialog", "APP " + packageName + " 是否宽松版: " + isRelaxedMode);
                
                // 检查宽松版的关闭次数
                int relaxedCount = relaxManager.getAppRelaxedCloseCount(app);
                android.util.Log.d("SettingsDialog", "APP " + packageName + " 今日宽松版关闭次数: " + relaxedCount);
                
                // 通知服务配置已更改
                FloatService.notifyIntervalChanged();
                       
                // 显示提示信息
                showIntervalExplanation(selectedInterval);
                
                dialog.dismiss();
               });
        DialogHeaderHelper.createClosable(builder, fullTitle).show();
    }
    
    /**
     * 显示时间间隔说明
     */
    public void showIntervalExplanation(int interval) {
        StringBuilder explanation = new StringBuilder();
        explanation.append("新的时长，将在下次成功关闭悬浮窗后生效");

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setMessage(explanation.toString());
        DialogHeaderHelper.createClosable(builder, "解禁时长说明").show();
    }

    /**
     * 显示免答题设置对话框。
     */
    public void showLeisureTimeDialog() {
        showLeisureTimeDialog(context instanceof LifecycleOwner ? (LifecycleOwner) context : null);
    }

    /**
     * 显示免答题设置对话框，并绑定调用方生命周期以实现 5 分钟自动关闭（含离开后返回本 APP）。
     */
    public void showLeisureTimeDialog(@Nullable LifecycleOwner lifecycleOwner) {
        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_leisure_time, null);
        TextView description = dialogView.findViewById(R.id.tv_leisure_description);
        TextView scheduleNotice = dialogView.findViewById(R.id.tv_leisure_schedule_notice);
        LeisureModeViews relaxedViews = new LeisureModeViews(
                LeisureTimeManager.LeisureMode.RELAXED,
                new RelaxedSlotRowViews[] {
                        new RelaxedSlotRowViews(
                                LeisureTimeManager.RelaxedSlot.LARGE_1,
                                dialogView.findViewById(R.id.fl_toggle_relaxed_slot_large_1),
                                dialogView.findViewById(R.id.btn_toggle_relaxed_slot_large_1),
                                dialogView.findViewById(R.id.row_edit_relaxed_slot_large_1),
                                dialogView.findViewById(R.id.tv_relaxed_slot_large_1_title),
                                dialogView.findViewById(R.id.tv_relaxed_slot_large_1_summary),
                                dialogView.findViewById(R.id.tv_relaxed_slot_large_1_status)),
                        new RelaxedSlotRowViews(
                                LeisureTimeManager.RelaxedSlot.LARGE_2,
                                dialogView.findViewById(R.id.fl_toggle_relaxed_slot_large_2),
                                dialogView.findViewById(R.id.btn_toggle_relaxed_slot_large_2),
                                dialogView.findViewById(R.id.row_edit_relaxed_slot_large_2),
                                dialogView.findViewById(R.id.tv_relaxed_slot_large_2_title),
                                dialogView.findViewById(R.id.tv_relaxed_slot_large_2_summary),
                                dialogView.findViewById(R.id.tv_relaxed_slot_large_2_status)),
                        new RelaxedSlotRowViews(
                                LeisureTimeManager.RelaxedSlot.SHORT,
                                dialogView.findViewById(R.id.fl_toggle_relaxed_slot_short),
                                dialogView.findViewById(R.id.btn_toggle_relaxed_slot_short),
                                dialogView.findViewById(R.id.row_edit_relaxed_slot_short),
                                dialogView.findViewById(R.id.tv_relaxed_slot_short_title),
                                dialogView.findViewById(R.id.tv_relaxed_slot_short_summary),
                                dialogView.findViewById(R.id.tv_relaxed_slot_short_status)),
                },
                null,
                dialogView.findViewById(R.id.tv_relaxed_leisure_countdown),
                dialogView.findViewById(R.id.tv_relaxed_leisure_remaining_count));
        LeisureModeViews strictViews = new LeisureModeViews(
                LeisureTimeManager.LeisureMode.STRICT,
                null,
                dialogView.findViewById(R.id.btn_start_strict_leisure_time),
                dialogView.findViewById(R.id.tv_strict_leisure_countdown),
                dialogView.findViewById(R.id.tv_strict_leisure_remaining_count));

        description.setText("开启期间，各 APP 关悬浮窗均无需答题\n每日凌晨 "
                + DateUtils.DAILY_QUOTA_RESET_HOUR + " 点重置可用次数");
        Runnable updateScheduleNotice = () -> {
            LeisureTimeManager.DailyLeisureQuota quota = leisureTimeManager.getDailyQuota();
            LinearLayout.LayoutParams descLp =
                    (LinearLayout.LayoutParams) description.getLayoutParams();
            String noticeText = buildLeisureScheduleNoticeText(quota);
            if (!noticeText.isEmpty()) {
                int targetMargin = dpToPx(6);
                if (descLp.bottomMargin != targetMargin) {
                    descLp.bottomMargin = targetMargin;
                    description.setLayoutParams(descLp);
                }
                if (!noticeText.contentEquals(scheduleNotice.getText())) {
                    scheduleNotice.setText(noticeText);
                }
                if (scheduleNotice.getVisibility() != View.VISIBLE) {
                    scheduleNotice.setVisibility(View.VISIBLE);
                }
            } else {
                int targetMargin = dpToPx(14);
                if (descLp.bottomMargin != targetMargin) {
                    descLp.bottomMargin = targetMargin;
                    description.setLayoutParams(descLp);
                }
                if (scheduleNotice.getVisibility() != View.GONE) {
                    scheduleNotice.setVisibility(View.GONE);
                }
            }
        };
        updateScheduleNotice.run();
        android.app.AlertDialog[] slotSettingsDialog = new android.app.AlertDialog[1];

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(dialogView);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "免答题");

        Handler stateHandler = new Handler(Looper.getMainLooper());
        LifecycleOwner resolvedOwner = lifecycleOwner != null
                ? lifecycleOwner
                : DialogHeaderHelper.findLifecycleOwner(context);
        Lifecycle lifecycle = resolvedOwner != null ? resolvedOwner.getLifecycle() : null;
        DialogAutoDismissController autoDismissController = new DialogAutoDismissController(
                context,
                dialog,
                lifecycle,
                Const.LEISURE_DIALOG_AUTO_DISMISS_MS,
                "leisure_dialog_auto_dismiss",
                silent -> {
                    if (silent) {
                        DialogAutoDismissController.dismissSilently(slotSettingsDialog[0]);
                        DialogAutoDismissController.dismissSilently(dialog);
                    } else {
                        DialogAutoDismissController.dismissSafely(slotSettingsDialog[0]);
                        DialogAutoDismissController.dismissSafely(dialog);
                    }
                });
        Runnable refreshLeisureState = new Runnable() {
            @Override
            public void run() {
                stateHandler.removeCallbacks(this);
                if (!dialog.isShowing()) {
                    return;
                }
                if (lifecycle == null || lifecycle.getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                    updateScheduleNotice.run();
                    updateLeisureStartState(relaxedViews);
                    updateLeisureStartState(strictViews);
                    long tickDelayMs = leisureTimeManager.getNextCountdownRefreshDelayMillis(
                            LEISURE_STATE_REFRESH_INTERVAL_MS);
                    long refreshIntervalMs = tickDelayMs > 0L
                            ? tickDelayMs
                            : LEISURE_STATE_REFRESH_INTERVAL_MS;
                    stateHandler.postDelayed(this, refreshIntervalMs);
                }
            }
        };
        setupRelaxedSlotRows(relaxedViews, dialogView, slotSettingsDialog, refreshLeisureState);

        LifecycleEventObserver refreshLifecycleObserver = (source, event) -> {
            switch (event) {
                case ON_START:
                case ON_RESUME:
                    refreshLeisureState.run();
                    break;
                case ON_STOP:
                case ON_DESTROY:
                    stateHandler.removeCallbacks(refreshLeisureState);
                    break;
                default:
                    break;
            }
        };

        dialog.setOnShowListener(ignored -> {
            setLeisureStartListener(
                    strictViews, dialogView, refreshLeisureState);
            refreshLeisureState.run();
        });
        dialog.setOnDismissListener(ignored -> {
            autoDismissController.release();
            stateHandler.removeCallbacks(refreshLeisureState);
            if (lifecycle != null) {
                lifecycle.removeObserver(refreshLifecycleObserver);
            }
            DialogAutoDismissController.dismissSafely(slotSettingsDialog[0]);
        });
        dialog.show();
        // 先注册自动关闭监听，确保返回时若已超时会先关闭再执行刷新
        autoDismissController.start();
        if (lifecycle != null) {
            lifecycle.addObserver(refreshLifecycleObserver);
        }
    }

    /** 绑定宽松版 3 个槽位的独立启停开关（互斥单开）与独立设置弹窗入口。 */
    private void setupRelaxedSlotRows(
            LeisureModeViews views,
            View dialogView,
            android.app.AlertDialog[] slotSettingsDialog,
            Runnable refreshLeisureState) {
        refreshRelaxedSlots(views);
        for (RelaxedSlotRowViews row : views.slotRows) {
            row.toggleContainer.setOnClickListener(v -> {
                if (row.toggle.isEnabled()) {
                    row.toggle.performClick();
                }
            });
            row.toggle.setOnClickListener(v ->
                    handleRelaxedSlotToggleClick(row, dialogView, refreshLeisureState));
            row.editRow.setOnClickListener(v -> {
                if (slotSettingsDialog[0] != null && slotSettingsDialog[0].isShowing()) {
                    slotSettingsDialog[0].dismiss();
                }
                slotSettingsDialog[0] = showRelaxedSlotSettingsDialog(
                        row.slot, refreshLeisureState);
            });
        }
    }

    /** 处理宽松版单个槽位开关点击：已待触发则取消，否则校验前置条件并互斥开启该槽位。 */
    private void handleRelaxedSlotToggleClick(
            RelaxedSlotRowViews row,
            View dialogView,
            Runnable refreshLeisureState) {
        if (leisureTimeManager.isLeisureTimeArmed(LeisureTimeManager.LeisureMode.RELAXED)
                && row.slot == leisureTimeManager.getArmedRelaxedSlot()) {
            leisureTimeManager.cancelPendingLeisureTime(LeisureTimeManager.LeisureMode.RELAXED);
            FloatService.notifyLeisureTimeChanged();
            refreshLeisureState.run();
            return;
        }
        if (!scheduleManager.isAntiAddictionActiveNow()) {
            int todayMinutes = scheduleManager.getTodayScheduledMinutes();
            String message = todayMinutes <= 0
                    ? "今日无防沉迷时段，无需开启免答题"
                    : "当前不在防沉迷时段内，无需开启免答题";
            UiFeedback.show(dialogView, message);
            refreshLeisureState.run();
            return;
        }
        if (leisureTimeManager.isLeisureTimeActive(LeisureTimeManager.LeisureMode.RELAXED)) {
            UiFeedback.show(dialogView, "宽松版正在进行中");
            refreshLeisureState.run();
            return;
        }
        if (leisureTimeManager.isAnyLeisureTimeActive()) {
            UiFeedback.show(dialogView, "免答题正在进行中");
            refreshLeisureState.run();
            return;
        }
        LeisureTimeManager.DailyLeisureQuota quota = leisureTimeManager.getDailyQuota();
        if (quota.getRelaxedTotalLimit() <= 0) {
            UiFeedback.showError(dialogView, "当前宽松版不可用，可使用严格版应急");
            refreshLeisureState.run();
            return;
        }
        int remaining = leisureTimeManager.getLeisureRemainingCountToday(
                LeisureTimeManager.LeisureMode.RELAXED);
        if (remaining <= 0) {
            LeisureTimeManager.RelaxedRemainingDisplay display =
                    leisureTimeManager.getRelaxedRemainingDisplayToday();
            String message = display.eveningExhausted
                    ? "宽松版20点后限用1次，已用完"
                    : "宽松版今日次数已用完";
            UiFeedback.showError(dialogView, message);
            refreshLeisureState.run();
            return;
        }
        if (!leisureTimeManager.isRelaxedSlotAvailableToday(row.slot)) {
            UiFeedback.showError(dialogView, row.slot.getDisplayName() + "今日已使用");
            refreshLeisureState.run();
            return;
        }
        if (leisureTimeManager.isRelaxedTriggerCoolingDown()) {
            UiFeedback.showError(
                    dialogView,
                    buildRelaxedCooldownMessage(
                            leisureTimeManager.getRelaxedTriggerCooldownRemainingMillis()));
            refreshLeisureState.run();
            return;
        }
        if (leisureTimeManager.tryArmRelaxedSlot(row.slot)) {
            FloatService.notifyLeisureTimeChanged();
        }
        refreshLeisureState.run();
    }

    private void hideSoftKeyboard(View view) {
        if (view == null) {
            return;
        }
        InputMethodManager imm = (InputMethodManager)
                context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    /** 刷新宽松版 3 个槽位的开关、摘要及“已用”提示，返回今日剩余总次数。 */
    private int refreshRelaxedSlots(LeisureModeViews views) {
        int totalRemaining = leisureTimeManager.getLeisureRemainingCountToday(
                LeisureTimeManager.LeisureMode.RELAXED);
        boolean relaxedActive = leisureTimeManager.isLeisureTimeActive(
                LeisureTimeManager.LeisureMode.RELAXED);
        boolean anyActive = leisureTimeManager.isAnyLeisureTimeActive();
        boolean coolingDown = leisureTimeManager.isRelaxedTriggerCoolingDown();
        LeisureTimeManager.RelaxedSlot activeSlot = relaxedActive
                ? leisureTimeManager.getActiveRelaxedSlot()
                : null;
        LeisureTimeManager.RelaxedSlot armedSlot = !relaxedActive
                ? leisureTimeManager.getArmedRelaxedSlot()
                : null;

        // 待触发期间若因调整时段等导致当前无可用宽松槽位，自动取消待触发态
        if (!relaxedActive
                && leisureTimeManager.isLeisureTimeArmed(LeisureTimeManager.LeisureMode.RELAXED)
                && armedSlot == null) {
            leisureTimeManager.cancelPendingLeisureTime(LeisureTimeManager.LeisureMode.RELAXED);
            FloatService.notifyLeisureTimeChanged();
        }

        for (RelaxedSlotRowViews row : views.slotRows) {
            row.summaryText.setText(leisureTimeManager.getRelaxedSlotSummaryText(row.slot));
            if (relaxedActive && row.slot == activeSlot) {
                row.toggle.setEnabled(false);
                row.toggle.setTextOn("进行中");
                row.toggle.setChecked(true);
                row.toggle.setAlpha(1.0f);
                row.titleText.setEnabled(true);
                row.summaryText.setEnabled(true);
                row.statusText.setVisibility(View.GONE);
                continue;
            }
            boolean available = leisureTimeManager.isRelaxedSlotAvailableToday(row.slot);
            boolean isArmed = row.slot == armedSlot;
            boolean canTurnOn = !anyActive && !coolingDown && available;
            // 保持开关可点击，以便在已用、冷却中或余次用尽时向用户提示具体原因
            row.toggle.setEnabled(true);
            row.toggle.setTextOn("");
            row.toggle.setTextOff("");
            row.toggle.setChecked(isArmed);
            row.toggle.setAlpha((isArmed || canTurnOn) ? 1.0f : 0.45f);
            boolean textEnabled = isArmed || (!anyActive && available);
            row.titleText.setEnabled(textEnabled);
            row.summaryText.setEnabled(textEnabled);
            String status = leisureTimeManager.getRelaxedSlotStatusHintToday(row.slot);
            row.statusText.setText(status);
            row.statusText.setEnabled(false);
            row.statusText.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
        }
        return totalRemaining;
    }

    /** 单个宽松版槽位（大档 1 / 大档 2 / 小档）的独立设置弹窗。 */
    private android.app.AlertDialog showRelaxedSlotSettingsDialog(
            LeisureTimeManager.RelaxedSlot slot, Runnable onSavedRefresh) {
        View dialogView = LayoutInflater.from(context)
                .inflate(R.layout.dialog_leisure_slot_settings, null);
        EditText minutesInput = dialogView.findViewById(R.id.et_leisure_slot_minutes);
        RadioGroup modeGroup = dialogView.findViewById(R.id.rg_leisure_slot_mode);
        RadioButton validityRadio = dialogView.findViewById(R.id.rb_leisure_slot_mode_validity);
        RadioButton windowRadio = dialogView.findViewById(R.id.rb_leisure_slot_mode_window);
        View windowSection = dialogView.findViewById(R.id.ll_leisure_slot_window_section);
        EditText windowInput = dialogView.findViewById(R.id.et_leisure_slot_window_minutes);
        TextView activeNotice = dialogView.findViewById(R.id.tv_leisure_slot_active_notice);

        int savedMinutes = leisureTimeManager.getRelaxedSlotMinutes(slot);
        minutesInput.setText(String.valueOf(savedMinutes));
        minutesInput.setHint(slot.getMinMinutes() + "-" + slot.getMaxMinutes());

        boolean isWindowMode = leisureTimeManager.getRelaxedSlotDurationMode(slot)
                == LeisureTimeManager.RelaxedDurationMode.WINDOW_ACCUMULATED;
        validityRadio.setChecked(!isWindowMode);
        windowRadio.setChecked(isWindowMode);
        windowSection.setVisibility(isWindowMode ? View.VISIBLE : View.GONE);

        windowInput.setText(String.valueOf(leisureTimeManager.getRelaxedSlotWindowMinutes(slot)));
        Runnable updateWindowHint = () -> {
            Integer rawBase = parseInteger(minutesInput);
            int baseForHint = rawBase != null
                    ? slot.clampMinutes(rawBase)
                    : leisureTimeManager.getRelaxedSlotMinutes(slot);
            windowInput.setHint(baseForHint + "-" + slot.getMaxWindowMinutes());
        };
        updateWindowHint.run();

        modeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            boolean showWindow = checkedId == R.id.rb_leisure_slot_mode_window;
            windowSection.setVisibility(showWindow ? View.VISIBLE : View.GONE);
            if (!showWindow) {
                windowInput.setError(null);
            }
        });

        minutesInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                minutesInput.setError(null);
                updateWindowHint.run();
            }
        });
        windowInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                windowInput.setError(null);
            }
        });
        TextView.OnEditorActionListener doneListener = (v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                hideSoftKeyboard(v);
                v.clearFocus();
                return true;
            }
            return false;
        };
        minutesInput.setOnEditorActionListener(doneListener);
        windowInput.setOnEditorActionListener(doneListener);

        activeNotice.setVisibility(
                leisureTimeManager.isLeisureTimeActive(LeisureTimeManager.LeisureMode.RELAXED)
                        ? View.VISIBLE
                        : View.GONE);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(dialogView)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(
                builder, slot.getDisplayName());
        dialog.setOnShowListener(ignored ->
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    minutesInput.setError(null);
                    windowInput.setError(null);

                    Integer baseMinutes = parseInteger(minutesInput);
                    boolean valid = validateIntegerInput(
                            minutesInput,
                            baseMinutes,
                            slot.getMinMinutes(),
                            slot.getMaxMinutes(),
                            "豁免时长");
                    LeisureTimeManager.RelaxedDurationMode selectedMode = windowRadio.isChecked()
                            ? LeisureTimeManager.RelaxedDurationMode.WINDOW_ACCUMULATED
                            : LeisureTimeManager.RelaxedDurationMode.VALIDITY;
                    Integer windowMinutes = null;
                    if (selectedMode == LeisureTimeManager.RelaxedDurationMode.WINDOW_ACCUMULATED) {
                        windowMinutes = parseInteger(windowInput);
                        int minWindow = baseMinutes != null
                                ? slot.clampMinutes(baseMinutes)
                                : leisureTimeManager.getRelaxedSlotMinutes(slot);
                        valid &= validateIntegerInput(
                                windowInput,
                                windowMinutes,
                                minWindow,
                                slot.getMaxWindowMinutes(),
                                "窗口时长");
                    }
                    if (!valid) {
                        return;
                    }

                    leisureTimeManager.setRelaxedSlotMinutes(slot, baseMinutes);
                    leisureTimeManager.setRelaxedSlotDurationMode(slot, selectedMode);
                    if (selectedMode == LeisureTimeManager.RelaxedDurationMode.WINDOW_ACCUMULATED) {
                        leisureTimeManager.setRelaxedSlotWindowMinutes(slot, windowMinutes);
                    }
                    hideSoftKeyboard(v);
                    dialog.dismiss();
                    FloatService.notifyLeisureTimeChanged();
                    if (onSavedRefresh != null) {
                        onSavedRefresh.run();
                    }
                }));
        dialog.show();
        return dialog;
    }

    private void setLeisureStartListener(
            LeisureModeViews targetViews,
            View dialogView,
            Runnable refreshLeisureState) {
        targetViews.startButton.setOnClickListener(v -> {
            if (leisureTimeManager.isLeisureTimeArmed(targetViews.mode)) {
                leisureTimeManager.cancelPendingLeisureTime(targetViews.mode);
                FloatService.notifyLeisureTimeChanged();
                refreshLeisureState.run();
                return;
            }
            if (!scheduleManager.isAntiAddictionActiveNow()) {
                int todayMinutes = scheduleManager.getTodayScheduledMinutes();
                String message = todayMinutes <= 0
                        ? "今日无防沉迷时段，无需开启免答题"
                        : "当前不在防沉迷时段内，无需开启免答题";
                UiFeedback.show(dialogView, message);
                refreshLeisureState.run();
                return;
            }
            if (targetViews.mode == LeisureTimeManager.LeisureMode.RELAXED) {
                LeisureTimeManager.DailyLeisureQuota quota = leisureTimeManager.getDailyQuota();
                if (quota.getRelaxedTotalLimit() <= 0) {
                    UiFeedback.showError(
                            dialogView,
                            "当前宽松版不可用，可使用严格版应急");
                    refreshLeisureState.run();
                    return;
                }
                // 跨天后的首次点击可能早于下一次定时刷新，先同步槽位与今日最新次数再保存。
                int remaining = refreshRelaxedSlots(targetViews);
                if (remaining <= 0 && !leisureTimeManager.isAnyLeisureTimeActive()) {
                    UiFeedback.showError(dialogView, "宽松版今日次数已用完");
                    refreshLeisureState.run();
                    return;
                }
            }
            if (leisureTimeManager.tryStartLeisureTime(targetViews.mode)) {
                FloatService.notifyLeisureTimeChanged();
            } else if (leisureTimeManager.isLeisureTimeActive(targetViews.mode)) {
                UiFeedback.show(dialogView, getLeisureModeName(targetViews.mode) + "正在进行中");
            } else if (leisureTimeManager.isAnyLeisureTimeActive()) {
                UiFeedback.show(dialogView, "免答题正在进行中");
            } else if (targetViews.mode == LeisureTimeManager.LeisureMode.RELAXED
                    && leisureTimeManager.getLeisureRemainingCountToday(
                            LeisureTimeManager.LeisureMode.RELAXED) > 0
                    && leisureTimeManager.isRelaxedTriggerCoolingDown()) {
                UiFeedback.showError(
                        dialogView,
                        buildRelaxedCooldownMessage(
                                leisureTimeManager.getRelaxedTriggerCooldownRemainingMillis()));
            } else {
                UiFeedback.showError(
                        dialogView,
                        getLeisureModeName(targetViews.mode) + "今日次数已用完");
            }
            refreshLeisureState.run();
        });
    }

    private void updateLeisureStartState(LeisureModeViews views) {
        int dailyLimit = leisureTimeManager.getLeisureDailyCount(views.mode);
        int remaining;
        if (views.mode == LeisureTimeManager.LeisureMode.RELAXED) {
            LeisureTimeManager.RelaxedRemainingDisplay display =
                    leisureTimeManager.getRelaxedRemainingDisplayToday();
            refreshRelaxedSlots(views);
            String fullText = display.fullText();
            if (!fullText.contentEquals(views.remainingCountText.getText())) {
                if (display.suffixText.isEmpty()) {
                    views.remainingCountText.setText(display.baseText);
                } else if (display.eveningCapped) {
                    SpannableString spannable = new SpannableString(fullText);
                    int suffixStart = display.baseText.length() + 3;
                    spannable.setSpan(
                            new ForegroundColorSpan(
                                    ContextCompat.getColor(context, R.color.status_warning)),
                            suffixStart,
                            fullText.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    views.remainingCountText.setText(spannable);
                } else {
                    views.remainingCountText.setText(fullText);
                }
            }
            updateLeisureCountdown(views);
            return;
        }

        remaining = leisureTimeManager.getLeisureRemainingCountToday(views.mode);
        views.remainingCountText.setText(
                "剩余 " + remaining + "/" + dailyLimit + " 次 · "
                        + LeisureTimeManager.STRICT_LEISURE_DURATION_MINUTES + "分钟");
        updateLeisureCountdown(views);

        if (leisureTimeManager.isLeisureTimeActive(views.mode)) {
            views.startButton.setEnabled(false);
            views.startButton.setTextOn("进行中");
            views.startButton.setChecked(true);
            return;
        }

        if (leisureTimeManager.isLeisureTimeArmed(views.mode)) {
            views.startButton.setEnabled(true);
            views.startButton.setTextOn("");
            views.startButton.setChecked(true);
            return;
        }

        // 次数用完时不禁用开关：开关的禁用态与关闭态外观一致，禁用后点击毫无反馈，
        // 改为放行点击、由点击回调提示"今日次数已用完"
        views.startButton.setEnabled(true);
        views.startButton.setTextOff("");
        views.startButton.setChecked(false);
    }

    /**
     * 更新标题行右侧状态文案：
     * - 进行中：宽松版窗口累计仅展示窗口到期时刻，其余模式显示倒计时；
     * - 待触发：显式显示「待触发」或「待触发 · 槽位名」。
     */
    private void updateLeisureCountdown(LeisureModeViews views) {
        long remainingMillis = leisureTimeManager.getLeisureTimeRemainingMillis(views.mode);
        String text = "";

        if (remainingMillis > 0) {
            if (views.mode == LeisureTimeManager.LeisureMode.RELAXED) {
                if (leisureTimeManager.getActiveRelaxedDurationMode()
                        == LeisureTimeManager.RelaxedDurationMode.WINDOW_ACCUMULATED) {
                    text = buildRelaxedWindowExpiryText(
                            leisureTimeManager.getRelaxedActiveWindowEndMillis());
                } else {
                    text = "剩余 " + DateUtils.formatRemainingTime(remainingMillis);
                }
            } else {
                text = DateUtils.formatRemainingTime(remainingMillis);
            }
        } else if (views.mode == LeisureTimeManager.LeisureMode.RELAXED) {
            LeisureTimeManager.RelaxedSlot armedSlot = leisureTimeManager.getArmedRelaxedSlot();
            if (armedSlot != null) {
                text = "待触发 · " + armedSlot.getDisplayName();
            }
        } else if (leisureTimeManager.isLeisureTimeArmed(LeisureTimeManager.LeisureMode.STRICT)) {
            text = "待触发";
        }

        if (text.isEmpty()) {
            views.countdownText.setVisibility(View.GONE);
            return;
        }
        views.countdownText.setTextColor(ContextCompat.getColor(context, R.color.accent_countdown));
        views.countdownText.setTypeface(null, Typeface.BOLD);
        if (!text.contentEquals(views.countdownText.getText())) {
            views.countdownText.setText(text);
        }
        views.countdownText.setVisibility(View.VISIBLE);
    }

    static String buildRelaxedWindowExpiryText(long windowEndMillis) {
        String endText = DateUtils.formatHourMinute(windowEndMillis);
        return endText.isEmpty() ? "" : endText + " 到期";
    }

    static String buildLeisureScheduleNoticeText(LeisureTimeManager.DailyLeisureQuota quota) {
        if (quota == null || !quota.isRelaxedQuotaReduced()) {
            return "";
        }
        String duration = ScheduleManager.formatDurationChinese(quota.todayScheduledMinutes);
        return "指定时段生效中（今日防沉迷 " + duration + "），免答题额度已按时长适配";
    }

    static String buildRelaxedCooldownMessage(long cooldownRemainingMillis) {
        int remainingMinutes = (int) Math.max(1L, (cooldownRemainingMillis + 59_999L) / 60_000L);
        if (remainingMinutes < RELAXED_COOLDOWN_DETAILED_THRESHOLD_MINUTES) {
            return "距冷却期结束还剩 " + remainingMinutes + " 分钟";
        }
        return "还在 3h 冷却期内";
    }

    private String getLeisureModeName(LeisureTimeManager.LeisureMode mode) {
        return mode == LeisureTimeManager.LeisureMode.STRICT ? "严格版" : "宽松版";
    }

    private static class RelaxedSlotRowViews {
        private final LeisureTimeManager.RelaxedSlot slot;
        private final View toggleContainer;
        private final ToggleButton toggle;
        private final View editRow;
        private final TextView titleText;
        private final TextView summaryText;
        private final TextView statusText;

        private RelaxedSlotRowViews(
                LeisureTimeManager.RelaxedSlot slot,
                View toggleContainer,
                ToggleButton toggle,
                View editRow,
                TextView titleText,
                TextView summaryText,
                TextView statusText) {
            this.slot = slot;
            this.toggleContainer = toggleContainer;
            this.toggle = toggle;
            this.editRow = editRow;
            this.titleText = titleText;
            this.summaryText = summaryText;
            this.statusText = statusText;
        }
    }

    private static class LeisureModeViews {
        private final LeisureTimeManager.LeisureMode mode;
        private final RelaxedSlotRowViews[] slotRows;
        private final ToggleButton startButton;
        private final TextView countdownText;
        private final TextView remainingCountText;

        private LeisureModeViews(
                LeisureTimeManager.LeisureMode mode,
                RelaxedSlotRowViews[] slotRows,
                ToggleButton startButton,
                TextView countdownText,
                TextView remainingCountText) {
            this.mode = mode;
            this.slotRows = slotRows;
            this.startButton = startButton;
            this.countdownText = countdownText;
            this.remainingCountText = remainingCountText;
        }
    }

    private Integer parseInteger(EditText input) {
        String value = input.getText().toString().trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
    
    /**
     * 显示标签设置对话框
     */
    public void showTagSettingDialog(Runnable onSettingChanged) {
        TagFlowLayout targetFlow = new TagFlowLayout(context, dpToPx(8), dpToPx(10));
        targetFlow.setClipChildren(false);
        targetFlow.setClipToPadding(false);
        targetFlow.setPadding(dpToPx(24), dpToPx(8), dpToPx(24), dpToPx(20));

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(targetFlow);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "设定目标");
        renderTargetCards(targetFlow, dialog, onSettingChanged);
        dialog.show();
    }

    private void renderTargetCards(
            TagFlowLayout targetFlow,
            android.app.AlertDialog dialog,
            Runnable onSettingChanged) {
        String[] availableTags = appSettingsManager.getAvailableTags();
        String currentTag = appSettingsManager.getMotivationTag();
        targetFlow.removeAllViews();

        for (String label : availableTags) {
            boolean isCustomTag = !AppSettingsManager.isPredefinedMotivationTag(label);
            android.widget.FrameLayout targetCard = createTargetCard(
                    label, label.equals(currentTag), isCustomTag, targetFlow, dialog, onSettingChanged);
            targetFlow.addView(targetCard, new TagFlowLayout.LayoutParams(
                    TagFlowLayout.LayoutParams.WRAP_CONTENT, dpToPx(34)));
        }

        TextView addCard = createAddTargetCard();
        addCard.setOnClickListener(v -> {
            dialog.dismiss();
            showCustomTagInputDialog(onSettingChanged);
        });
        targetFlow.addView(addCard, new TagFlowLayout.LayoutParams(
                TagFlowLayout.LayoutParams.WRAP_CONTENT, dpToPx(34)));
    }

    private android.widget.FrameLayout createTargetCard(
            String label,
            boolean selected,
            boolean isCustomTag,
            TagFlowLayout targetFlow,
            android.app.AlertDialog dialog,
            Runnable onSettingChanged) {
        android.widget.FrameLayout container = new android.widget.FrameLayout(context);
        TextView card = isCustomTag
                ? createCustomOptionCard(label, selected)
                : createOptionCard(label, selected);
        card.setOnClickListener(v -> {
            appSettingsManager.setMotivationTag(label);
            if (onSettingChanged != null) {
                onSettingChanged.run();
            }
            renderTargetCards(targetFlow, dialog, onSettingChanged);
        });
        container.addView(card, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

        if (isCustomTag) {
            TextView deleteButton = new TextView(context);
            deleteButton.setBackground(createCircularDrawable(0xFFE84B4B));
            deleteButton.setGravity(Gravity.CENTER);
            deleteButton.setText("×");
            deleteButton.setTextSize(15);
            deleteButton.setTextColor(0xFFFFFFFF);
            deleteButton.setContentDescription("删除" + label);
            deleteButton.setVisibility(View.GONE);
            deleteButton.setOnClickListener(v -> {
                appSettingsManager.removeCustomMotivationTag(label);
                if (onSettingChanged != null) {
                    onSettingChanged.run();
                }
                renderTargetCards(targetFlow, dialog, onSettingChanged);
            });
            android.widget.FrameLayout.LayoutParams deleteParams =
                    new android.widget.FrameLayout.LayoutParams(dpToPx(18), dpToPx(18), Gravity.TOP | Gravity.END);
            deleteParams.topMargin = -dpToPx(5);
            deleteParams.rightMargin = -dpToPx(5);
            container.addView(deleteButton, deleteParams);
            card.setOnLongClickListener(v -> {
                deleteButton.setVisibility(View.VISIBLE);
                return true;
            });
        }
        return container;
    }

    private TextView createAddTargetCard() {
        TextView card = new TextView(context);
        card.setBackground(createOptionCardBackground(
                false, ContextCompat.getColor(context, R.color.option_chip_bg)));
        card.setGravity(Gravity.CENTER);
        card.setPadding(dpToPx(14), 0, dpToPx(14), 0);
        card.setText("+");
        card.setTextSize(22);
        card.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        card.setContentDescription("添加自定义目标");
        return card;
    }

    private android.graphics.drawable.GradientDrawable createOptionCardBackground(
            boolean selected, int backgroundColor) {
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setColor(backgroundColor);
        background.setCornerRadius(dpToPx(17));
        background.setStroke(dpToPx(selected ? 2 : 1),
                ContextCompat.getColor(context,
                        selected ? R.color.option_chip_border_selected : R.color.option_chip_border));
        return background;
    }

    private android.graphics.drawable.GradientDrawable createCircularDrawable(int color) {
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        background.setColor(color);
        return background;
    }

    private static class TagFlowLayout extends android.view.ViewGroup {
        private final int horizontalSpacing;
        private final int verticalSpacing;

        private TagFlowLayout(Context context, int horizontalSpacing, int verticalSpacing) {
            super(context);
            this.horizontalSpacing = horizontalSpacing;
            this.verticalSpacing = verticalSpacing;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int availableWidth = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
            int usedWidth = 0;
            int rowHeight = 0;
            int totalHeight = getPaddingTop() + getPaddingBottom();
            boolean hasItemInRow = false;

            for (int index = 0; index < getChildCount(); index++) {
                View child = getChildAt(index);
                if (child.getVisibility() == GONE) continue;
                measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0);
                LayoutParams params = (LayoutParams) child.getLayoutParams();
                int childWidth = child.getMeasuredWidth() + params.leftMargin + params.rightMargin;
                int childHeight = child.getMeasuredHeight() + params.topMargin + params.bottomMargin;
                if (hasItemInRow && usedWidth + horizontalSpacing + childWidth > availableWidth) {
                    totalHeight += rowHeight + verticalSpacing;
                    usedWidth = 0;
                    rowHeight = 0;
                    hasItemInRow = false;
                }
                usedWidth += (hasItemInRow ? horizontalSpacing : 0) + childWidth;
                rowHeight = Math.max(rowHeight, childHeight);
                hasItemInRow = true;
            }
            if (hasItemInRow) {
                totalHeight += rowHeight;
            }
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec),
                    resolveSize(totalHeight, heightMeasureSpec));
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int availableWidth = getWidth() - getPaddingLeft() - getPaddingRight();
            int childLeft = getPaddingLeft();
            int childTop = getPaddingTop();
            int rowHeight = 0;

            for (int index = 0; index < getChildCount(); index++) {
                View child = getChildAt(index);
                if (child.getVisibility() == GONE) continue;
                LayoutParams params = (LayoutParams) child.getLayoutParams();
                int childWidth = child.getMeasuredWidth() + params.leftMargin + params.rightMargin;
                int childHeight = child.getMeasuredHeight() + params.topMargin + params.bottomMargin;
                if (childLeft > getPaddingLeft()
                        && childLeft - getPaddingLeft() + horizontalSpacing + childWidth > availableWidth) {
                    childLeft = getPaddingLeft();
                    childTop += rowHeight + verticalSpacing;
                    rowHeight = 0;
                }
                if (childLeft > getPaddingLeft()) {
                    childLeft += horizontalSpacing;
                }
                int childX = childLeft + params.leftMargin;
                int childY = childTop + params.topMargin;
                child.layout(childX, childY, childX + child.getMeasuredWidth(), childY + child.getMeasuredHeight());
                childLeft += childWidth;
                rowHeight = Math.max(rowHeight, childHeight);
            }
        }

        @Override
        protected LayoutParams generateDefaultLayoutParams() {
            return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        }

        @Override
        public LayoutParams generateLayoutParams(android.util.AttributeSet attrs) {
            return new LayoutParams(getContext(), attrs);
        }

        @Override
        protected LayoutParams generateLayoutParams(ViewGroup.LayoutParams params) {
            return new LayoutParams(params);
        }

        @Override
        protected boolean checkLayoutParams(ViewGroup.LayoutParams params) {
            return params instanceof LayoutParams;
        }

        private static class LayoutParams extends android.view.ViewGroup.MarginLayoutParams {
            private LayoutParams(int width, int height) {
                super(width, height);
            }

            private LayoutParams(Context context, android.util.AttributeSet attrs) {
                super(context, attrs);
            }

            private LayoutParams(ViewGroup.LayoutParams params) {
                super(params);
            }
        }
    }

    private int dpToPx(int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /**
     * 显示自定义标签输入对话框
     */
    public void showCustomTagInputDialog(Runnable onSettingChanged) {
        final EditText input = new EditText(context);
        // 设置输入长度限制
        input.setFilters(new InputFilter[] { new InputFilter.LengthFilter(12) });
        input.setHint("不超过 12 个字");
        String currentTag = appSettingsManager.getMotivationTag();
        if (!Const.TARGET_TO_BE_SET.equals(currentTag)
                && !AppSettingsManager.isPredefinedMotivationTag(currentTag)) {
            input.setText(currentTag);
            input.setSelection(input.length());
        }

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(createInputContainer(input))
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "定个目标");
        dialog.setOnShowListener(ignored ->
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                input.setError(null);
                String customTag = input.getText().toString().trim();
                if (customTag.isEmpty()) {
                    showInputError(input, "目标不能为空");
                    return;
                }
                appSettingsManager.addCustomMotivationTag(customTag);
                appSettingsManager.setMotivationTag(customTag);
                dialog.dismiss();
                UiFeedback.show(context, "已设置为：" + customTag);
                if (onSettingChanged != null) onSettingChanged.run();
            }));
        dialog.show();
    }
    
    public void showReminderStyleDialog(Runnable onSettingChanged) {
        final String[] styles = {
                AppSettingsManager.DEFAULT_REMINDER_STYLE,
                "励志",
                "毒舌",
                "幽默",
                "温馨",
                "理性",
                "挖苦",
                "严厉",
                "发人深省"
        };
        TagFlowLayout styleFlow = new TagFlowLayout(context, dpToPx(8), dpToPx(10));
        styleFlow.setClipChildren(false);
        styleFlow.setClipToPadding(false);
        styleFlow.setPadding(dpToPx(24), dpToPx(8), dpToPx(24), dpToPx(20));
        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(styleFlow);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "警示语风格");

        renderStyleCards(dialog, styleFlow, styles, onSettingChanged);
        dialog.show();
    }

    private void renderStyleCards(
            android.app.AlertDialog dialog,
            TagFlowLayout styleFlow,
            String[] styles,
            Runnable onSettingChanged) {
        String currentStyle = appSettingsManager.getReminderStyle();
        String currentCustomStyle = appSettingsManager.getReminderCustomStyle();
        styleFlow.removeAllViews();
        for (String style : styles) {
            TextView styleCard = createOptionCard(style, style.equals(currentStyle));
            styleCard.setOnClickListener(v -> {
                appSettingsManager.setReminderStyle(style);
                if (onSettingChanged != null) {
                    onSettingChanged.run();
                }
                renderStyleCards(dialog, styleFlow, styles, onSettingChanged);
            });
            styleFlow.addView(styleCard, new TagFlowLayout.LayoutParams(
                    TagFlowLayout.LayoutParams.WRAP_CONTENT, dpToPx(34)));
        }

        for (String customStyle : appSettingsManager.getCustomReminderStyles()) {
            boolean selected = "自定义".equals(currentStyle)
                    && customStyle.equals(currentCustomStyle);
            android.widget.FrameLayout styleCard = createCustomStyleCard(
                    customStyle,
                    selected,
                    dialog,
                    styleFlow,
                    styles,
                    onSettingChanged);
            styleFlow.addView(styleCard, new TagFlowLayout.LayoutParams(
                    TagFlowLayout.LayoutParams.WRAP_CONTENT, dpToPx(34)));
        }

        TextView addCard = createAddTargetCard();
        addCard.setContentDescription("添加自定义风格");
        addCard.setOnClickListener(v -> {
            dialog.dismiss();
            showCustomReminderStyleInputDialog(
                    onSettingChanged,
                    () -> showReminderStyleDialog(onSettingChanged));
        });
        styleFlow.addView(addCard, new TagFlowLayout.LayoutParams(
                TagFlowLayout.LayoutParams.WRAP_CONTENT, dpToPx(34)));
    }

    private TextView createOptionCard(String label, boolean selected) {
        return createOptionCard(
                label, selected, ContextCompat.getColor(context, R.color.option_chip_bg));
    }

    private TextView createCustomOptionCard(String label, boolean selected) {
        return createOptionCard(
                label, selected, ContextCompat.getColor(context, R.color.option_chip_custom_bg));
    }

    private TextView createOptionCard(String label, boolean selected, int backgroundColor) {
        TextView card = new TextView(context);
        card.setBackground(createOptionCardBackground(selected, backgroundColor));
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dpToPx(12), 0, dpToPx(12), 0);
        card.setText(label);
        card.setTextSize(14);
        card.setTextColor(ContextCompat.getColor(context, R.color.text_primary));
        card.setContentDescription(label);
        return card;
    }

    private android.widget.FrameLayout createCustomStyleCard(
            String style,
            boolean selected,
            android.app.AlertDialog dialog,
            TagFlowLayout styleFlow,
            String[] styles,
            Runnable onSettingChanged) {
        android.widget.FrameLayout container = new android.widget.FrameLayout(context);
        TextView card = createCustomOptionCard(style, selected);
        card.setOnClickListener(v -> {
            appSettingsManager.setReminderCustomStyle(style);
            appSettingsManager.setReminderStyle("自定义");
            if (onSettingChanged != null) {
                onSettingChanged.run();
            }
            renderStyleCards(dialog, styleFlow, styles, onSettingChanged);
        });
        container.addView(card, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

        TextView deleteButton = new TextView(context);
        deleteButton.setBackground(createCircularDrawable(0xFFE84B4B));
        deleteButton.setGravity(Gravity.CENTER);
        deleteButton.setText("×");
        deleteButton.setTextSize(15);
        deleteButton.setTextColor(0xFFFFFFFF);
        deleteButton.setContentDescription("删除" + style);
        deleteButton.setVisibility(View.GONE);
        deleteButton.setOnClickListener(v -> {
            appSettingsManager.removeCustomReminderStyle(style);
            if (onSettingChanged != null) {
                onSettingChanged.run();
            }
            renderStyleCards(dialog, styleFlow, styles, onSettingChanged);
        });
        android.widget.FrameLayout.LayoutParams deleteParams =
                new android.widget.FrameLayout.LayoutParams(dpToPx(18), dpToPx(18), Gravity.TOP | Gravity.END);
        deleteParams.topMargin = -dpToPx(5);
        deleteParams.rightMargin = -dpToPx(5);
        container.addView(deleteButton, deleteParams);
        card.setOnLongClickListener(v -> {
            deleteButton.setVisibility(View.VISIBLE);
            return true;
        });
        return container;
    }

    private LinearLayout createInputContainer(EditText input) {
        int contentPadding = dpToPx(24);
        LinearLayout inputContainer = new LinearLayout(context);
        inputContainer.setPadding(contentPadding, dpToPx(6), contentPadding, dpToPx(16));
        inputContainer.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return inputContainer;
    }

    private void showCustomReminderStyleInputDialog(
            Runnable onSettingChanged, Runnable onStyleSaved) {
        EditText input = new EditText(context);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(10)});
        input.setHint("不超过 10 个字");

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(createInputContainer(input))
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "自定义风格");
        dialog.setOnShowListener(ignored ->
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    input.setError(null);
                    String customStyle = input.getText().toString().trim();
                    if (customStyle.isEmpty()) {
                        showInputError(input, "请输入风格要求");
                        return;
                    }
                    appSettingsManager.addCustomReminderStyle(customStyle);
                    appSettingsManager.setReminderCustomStyle(customStyle);
                    appSettingsManager.setReminderStyle("自定义");
                    dialog.dismiss();
                    if (onSettingChanged != null) {
                        onSettingChanged.run();
                    }
                    if (onStyleSaved != null) {
                        onStyleSaved.run();
                    }
                }));
        dialog.show();
    }

    /**
     * 显示目标完成日期选择对话框
     */
    public void showTargetDateSettingDialog(Runnable onSettingChanged) {
        // 获取当前设置的日期
        String currentDate = appSettingsManager.getTargetCompletionDate();
        
        // 创建日期选择器
        android.app.DatePickerDialog datePickerDialog = new android.app.DatePickerDialog(
            context,
            (view, year, month, dayOfMonth) -> {
                // 格式化日期为 yyyy-MM-dd 格式
                String selectedDate = String.format("%04d-%02d-%02d", year, month + 1, dayOfMonth);
                appSettingsManager.setTargetCompletionDate(selectedDate);
                UiFeedback.show(context, "目标完成日期已设置为：" + selectedDate);
                
                // 通知设置页面更新按钮文本（如果当前在设置页面）
                if (context instanceof MainActivity) {
                    if (onSettingChanged != null) onSettingChanged.run();
                }
            },
            java.util.Calendar.getInstance().get(java.util.Calendar.YEAR),
            java.util.Calendar.getInstance().get(java.util.Calendar.MONTH),
            java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH)
        );
        
        // 设置最小日期为今天
        datePickerDialog.getDatePicker().setMinDate(System.currentTimeMillis());
        
        // 如果当前有设置日期，解析并设置为当前选择
        if (!Const.TARGET_TO_BE_SET.equals(currentDate) && !currentDate.isEmpty()) {
            try {
                java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault());
                java.util.Date date = sdf.parse(currentDate);
                if (date != null) {
                    java.util.Calendar cal = java.util.Calendar.getInstance();
                    cal.setTime(date);
                    datePickerDialog.updateDate(cal.get(java.util.Calendar.YEAR), 
                                               cal.get(java.util.Calendar.MONTH), 
                                               cal.get(java.util.Calendar.DAY_OF_MONTH));
                }
            } catch (Exception e) {
                android.util.Log.w("SettingsDialogManager", "解析当前日期失败", e);
            }
        }
        
        DialogHeaderHelper.attachClosableTitle(datePickerDialog, "选择目标完成日期");
        // 日期组件里已高亮所选日期，隐藏顶栏下方冗余的日期回显，并削减组件与按钮间的大段留白。
        // 必须在 show() 之前完成精简：若放到 OnShowListener 里做，弹窗已显示后再改尺寸会触发重新布局与重新居中，造成肉眼可见的位置跳变/闪烁。
        trimDatePickerChrome(datePickerDialog.getDatePicker());
        datePickerDialog.show();
    }

    /**
     * 精简日期选择器的多余视觉元素：
     * 1. 隐藏顶部显示所选日期的 header（日历里已高亮，无需重复展示）；
     * 2. 去掉日历组件底部的留白，使其贴近“取消/确定”按钮。
     */
    private void trimDatePickerChrome(android.widget.DatePicker datePicker) {
        if (datePicker == null) return;
        int headerId = context.getResources().getIdentifier("date_picker_header", "id", "android");
        if (headerId != 0) {
            View header = datePicker.findViewById(headerId);
            if (header != null) header.setVisibility(View.GONE);
        }
        datePicker.setPadding(datePicker.getPaddingLeft(), 0, datePicker.getPaddingRight(), 0);
        // Hiding the header leaves the framework minimum height in place.
        datePicker.setMinimumHeight(0);
    }
    
    public void showDouyinFirstTextCheckDelayDialog() {
        EditText input = new EditText(context);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(appSettingsManager.getDouyinFirstTextCheckDelayMs()));
        input.setSelectAllOnFocus(true);
        input.setHint("默认: " + AppSettingsManager.DEFAULT_DOUYIN_FIRST_TEXT_CHECK_DELAY_MS);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dpToPx(24), dpToPx(4), dpToPx(24), 0);
        layout.addView(input);

        TextView hint = new TextView(context);
        hint.setText("单位：毫秒。仅控制刚进入抖音、悬浮窗抢先显示后的首次文字检测；后续内容变化防抖不受影响。");
        hint.setTextSize(14);
        hint.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        layout.addView(hint);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(layout)
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "抖音首次文字检测延迟");
        dialog.setOnShowListener(ignored ->
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    input.setError(null);
                    Integer delayMs = parseInteger(input);
                    if (delayMs == null || delayMs < 0 || delayMs > 5000) {
                        showInputError(input, "请输入 0-5000 之间的数字");
                        return;
                    }
                    appSettingsManager.setDouyinFirstTextCheckDelayMs(delayMs);
                    dialog.dismiss();
                    UiFeedback.show(context, "抖音首次检测延迟已更新为 " + delayMs + "ms");
                }));
        dialog.show();
    }

    /**
     * 显示悬浮窗位置设置对话框
     */
    public void showFloatingPositionDialog() {
        showFloatingPositionDialog(
                "调整悬浮窗边缘位置\n（全局默认）",
                "说明：此处是各 APP 的默认设置，针对某个的可在首页对应卡片内修改",
                appSettingsManager.getFloatingTopOffset(),
                appSettingsManager.getFloatingBottomOffset(),
                (topOffset, bottomOffset) -> {
                    appSettingsManager.setFloatingTopOffset(topOffset);
                    appSettingsManager.setFloatingBottomOffset(bottomOffset);
                });
    }

    /**
     * 为指定APP显示悬浮窗位置设置对话框。
     */
    public void showFloatingPositionDialogForApp(CustomApp app) {
        if (app == null || app.getPackageName() == null || app.getPackageName().isEmpty()) {
            UiFeedback.showError(context, "无法获取当前 APP");
            return;
        }

        String packageName = app.getPackageName();
        showFloatingPositionDialog(
                "调整悬浮窗边缘位置\n（" + app.getAppName() + "）",
                "说明：此处设置仅对当前 APP 生效",
                appSettingsManager.getAppFloatingTopOffset(packageName),
                appSettingsManager.getAppFloatingBottomOffset(packageName),
                (topOffset, bottomOffset) -> {
                    appSettingsManager.setAppFloatingTopOffset(packageName, topOffset);
                    appSettingsManager.setAppFloatingBottomOffset(packageName, bottomOffset);
                });
    }

    private void showFloatingPositionDialog(String title, String hint,
                                            int currentTopOffset, int currentBottomOffset,
                                            FloatingPositionSaver saver) {
        // 创建自定义布局
        android.widget.LinearLayout layout = new android.widget.LinearLayout(context);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.setPadding(dpToPx(20), dpToPx(6), dpToPx(20), dpToPx(16));

        // 上边缘设置
        android.widget.TextView topLabel = new android.widget.TextView(context);
        topLabel.setText("上边缘距离顶部距离（像素）:");
        topLabel.setTextSize(16);
        topLabel.setTextColor(ContextCompat.getColor(context, R.color.text_primary));
        layout.addView(topLabel);

        final android.widget.EditText topEdit = new android.widget.EditText(context);
        topEdit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        topEdit.setText(String.valueOf(currentTopOffset));
        topEdit.setHint("默认: 130");
        layout.addView(topEdit);

        // 添加间距
        android.view.View spacer1 = new android.view.View(context);
        spacer1.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 30));
        layout.addView(spacer1);

        // 下边缘设置
        android.widget.TextView bottomLabel = new android.widget.TextView(context);
        bottomLabel.setText("下边缘距离底部距离（像素）:");
        bottomLabel.setTextSize(16);
        bottomLabel.setTextColor(ContextCompat.getColor(context, R.color.text_primary));
        layout.addView(bottomLabel);

        final android.widget.EditText bottomEdit = new android.widget.EditText(context);
        bottomEdit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        bottomEdit.setText(String.valueOf(currentBottomOffset));
        bottomEdit.setHint("默认: 230");
        layout.addView(bottomEdit);

        // 添加说明文字
        android.view.View spacer2 = new android.view.View(context);
        spacer2.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 20));
        layout.addView(spacer2);

        android.widget.TextView hintText = new android.widget.TextView(context);
        hintText.setText(hint);
        hintText.setTextSize(14);
        hintText.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        layout.addView(hintText);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(layout)
                .setPositiveButton("确定", null)
                .setNegativeButton("关闭", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, title);
        dialog.setOnShowListener(ignored ->
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                topEdit.setError(null);
                bottomEdit.setError(null);

                Integer topOffset = parseInteger(topEdit);
                Integer bottomOffset = parseInteger(bottomEdit);
                if (topOffset == null) {
                    showInputError(topEdit, "请输入有效的上边缘距离");
                    return;
                }
                if (bottomOffset == null) {
                    showInputError(bottomEdit, "请输入有效的下边缘距离");
                    return;
                }
                if (topOffset < 0 || topOffset > 300) {
                    showInputError(topEdit, "请输入 0-300 之间的数字");
                    return;
                }
                if (bottomOffset < 0 || bottomOffset > 400) {
                    showInputError(bottomEdit, "请输入 0-400 之间的数字");
                    return;
                }

                saver.save(topOffset, bottomOffset);
                dialog.dismiss();
                UiFeedback.show(context, "悬浮窗位置已更新");
            }));
        dialog.show();
    }

    private interface FloatingPositionSaver {
        void save(int topOffset, int bottomOffset);
    }
    
    /**
     * 更新日期按钮文本
     */
    public void updateDateButtonText(Button dateButton) {
        if (dateButton != null) {
            String currentDate = appSettingsManager.getTargetCompletionDate();
            dateButton.setText("完成日期: " + currentDate);
        }
    }

    /**
     * 返回当前答题类型。
     */
    public ChallengeType getChallengeType() {
        return challengeSettingsManager.getChallengeType();
    }

    /**
     * 切换答题类型。算术题 / 推理题切换后弹出对应的难度设置弹窗。
     *
     * @param onApplied 切换成功后回调（用于刷新页面选中态）
     */
    public void applyChallengeTypeSelection(ChallengeType selectedType, Runnable onApplied) {
        challengeSettingsManager.setChallengeType(selectedType);
        android.util.Log.d("SettingsDialog", "答题类型设置: 已设置题型=" + selectedType.getDisplayName()
                + " (枚举=" + selectedType + ")");
        if (selectedType == ChallengeType.ARITHMETIC) {
            showArithmeticDifficultyDialog(onApplied);
        } else if (selectedType == ChallengeType.REASONING) {
            showReasoningDifficultyDialog(onApplied);
        } else {
            UiFeedback.show(context, "已设置为" + selectedType.getDisplayName());
        }
        if (onApplied != null) {
            onApplied.run();
        }
    }

    /** 算术题生效难度文案：default 显示「默认」，custom 显示「自定义」。 */
    public String getMathDifficultyModeLabel() {
        return "custom".equals(challengeSettingsManager.getMathDifficultyMode())
                ? "自定义"
                : "默认";
    }

    /** 推理题生效难度文案：未指定档位显示「默认」，否则显示档位名。 */
    public String getReasoningDifficultyLevelLabel() {
        int level = challengeSettingsManager.getReasoningDifficultyLevel();
        return level == ChallengeSettingsManager.REASONING_LEVEL_DEFAULT
                ? "默认"
                : reasoningDifficultyLabels()[level];
    }

    private String[] reasoningDifficultyLabels() {
        return new String[]{"基础", "进阶", "挑战"};
    }

    private void showReasoningDifficultyDialog(Runnable onDifficultyChanged) {
        String[] difficultyLabels = reasoningDifficultyLabels();
        CharSequence[] difficultyOptions = new CharSequence[difficultyLabels.length + 1];
        difficultyOptions[0] = formatReasoningDefaultOption(difficultyLabels);
        System.arraycopy(difficultyLabels, 0, difficultyOptions, 1, difficultyLabels.length);
        int currentLevel = challengeSettingsManager.getReasoningDifficultyLevel();
        int checkedItem = currentLevel == ChallengeSettingsManager.REASONING_LEVEL_DEFAULT
                ? 0
                : currentLevel + 1;

        // 自定义内容：单选列表 + 底部灰色备注（说明难度按心算评定）
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), 0, dp(16), dp(14));

        ListView optionList = new ListView(context);
        optionList.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        optionList.setAdapter(new ArrayAdapter<>(context,
                android.R.layout.simple_list_item_single_choice, difficultyOptions));
        optionList.setItemChecked(checkedItem, true);

        TextView note = new TextView(context);
        note.setText("注：难度是基于心算");
        note.setTextSize(12);
        note.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        note.setPadding(0, dp(4), 0, dp(4));

        content.addView(optionList);
        content.addView(note);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(content);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "推理题难度设置");
        optionList.setOnItemClickListener((parent, view, position, id) -> {
            int level = position == 0
                    ? ChallengeSettingsManager.REASONING_LEVEL_DEFAULT
                    : position - 1;
            challengeSettingsManager.setReasoningDifficultyLevel(level);
            // 立即预取新档位题目：题目缓存按难度档分开存，新档位未拉取过时只能出预置题
            ChallengeQuestionProvider.prefetchReasoning(context, level);
            dialog.dismiss();
            UiFeedback.show(context, "已设置推理题难度为" + difficultyOptions[position]);
            if (onDifficultyChanged != null) {
                onDifficultyChanged.run();
            }
        });
        dialog.show();
    }

    private CharSequence formatReasoningDefaultOption(String[] difficultyLabels) {
        String label = "默认";
        String hint = "  " + String.join(
                "、", Arrays.copyOf(difficultyLabels, 2)) + "的混合";
        SpannableString option = new SpannableString(label + hint);
        int hintStart = label.length();
        option.setSpan(
                new ForegroundColorSpan(ContextCompat.getColor(context, R.color.text_tertiary)),
                hintStart,
                option.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        option.setSpan(
                new RelativeSizeSpan(0.8f),
                hintStart,
                option.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return option;
    }

    /**
     * 显示算术题难度设置对话框（「题目类型」页选择算术题后弹出）。
     *
     * @param onDifficultyChanged 难度设置流程结束后的回调（用于刷新页面上显示的当前难度）
     */
    public void showArithmeticDifficultyDialog(Runnable onDifficultyChanged) {
        String[] difficultyOptions = {"默认", "自定义"};
        String currentMode = challengeSettingsManager.getMathDifficultyMode();
        int checkedItem = "custom".equals(currentMode) ? 1 : 0;

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
            .setSingleChoiceItems(difficultyOptions, checkedItem, (dialog, which) -> {
                if (which == 0) {
                    // 选择默认难度
                    challengeSettingsManager.setMathDifficultyMode("default");
                    dialog.dismiss();
                    UiFeedback.show(context, "已设置为默认");
                    if (onDifficultyChanged != null) {
                        onDifficultyChanged.run();
                    }
                } else if (which == 1) {
                    // 选择自定义难度
                    challengeSettingsManager.setMathDifficultyMode("custom");
                    dialog.dismiss();
                    showCustomMathDifficultyDialog(onDifficultyChanged);
                }
            });
        DialogHeaderHelper.createClosable(builder, "算术题难度设置").show();
    }

    /**
     * 显示自定义算术题难度设置对话框
     */
    private void showCustomMathDifficultyDialog(Runnable onDifficultyChanged) {
        // 创建自定义布局的弹窗
        android.view.LayoutInflater inflater = android.view.LayoutInflater.from(context);
        android.view.View dialogView = inflater.inflate(R.layout.dialog_math_difficulty_custom, null);
        
        EditText additionDigitsInput = dialogView.findViewById(R.id.et_addition_digits);
        EditText subtractionDigitsInput = dialogView.findViewById(R.id.et_subtraction_digits);
        EditText multiplierDigitsInput =
                dialogView.findViewById(R.id.et_multiplication_multiplier_digits);
        AutoCompleteTextView multiplierTierInput =
                dialogView.findViewById(R.id.act_multiplication_multiplier_tier);
        EditText multiplicandDigitsInput =
                dialogView.findViewById(R.id.et_multiplication_multiplicand_digits);
        AutoCompleteTextView multiplicandTierInput =
                dialogView.findViewById(R.id.act_multiplication_multiplicand_tier);

        additionDigitsInput.setText(String.valueOf(
                challengeSettingsManager.getMathAdditionDigits()));
        subtractionDigitsInput.setText(String.valueOf(
                challengeSettingsManager.getMathSubtractionDigits()));
        multiplierDigitsInput.setText(String.valueOf(
                challengeSettingsManager.getMathMultiplicationMultiplierDigits()));
        multiplicandDigitsInput.setText(String.valueOf(
                challengeSettingsManager.getMathMultiplicationMultiplicandDigits()));
        bindMultiplicationTierInput(
                multiplierDigitsInput,
                multiplierTierInput,
                challengeSettingsManager.getMathMultiplicationMultiplierTier());
        bindMultiplicationTierInput(
                multiplicandDigitsInput,
                multiplicandTierInput,
                challengeSettingsManager.getMathMultiplicationMultiplicandTier());

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(dialogView)
                .setPositiveButton("保存", null)
                .setNegativeButton("关闭", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "数字位数设置");
        dialog.setOnShowListener(ignored ->
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (!saveCustomMathDifficulty(
                        additionDigitsInput,
                        subtractionDigitsInput,
                        multiplierDigitsInput,
                        multiplierTierInput,
                        multiplicandDigitsInput,
                        multiplicandTierInput)) {
                    return;
                }
                dialog.dismiss();
                UiFeedback.show(context, "已保存自定义难度设置");
            }));
        // 难度模式在点选「自定义」时就已写入；无论保存还是直接关闭，都要刷新页面上显示的当前难度
        dialog.setOnDismissListener(ignored -> {
            if (onDifficultyChanged != null) {
                onDifficultyChanged.run();
            }
        });
        dialog.show();
    }

    private boolean saveCustomMathDifficulty(
            EditText additionInput,
            EditText subtractionInput,
            EditText multiplierInput,
            AutoCompleteTextView multiplierTierInput,
            EditText multiplicandInput,
            AutoCompleteTextView multiplicandTierInput) {
        additionInput.setError(null);
        subtractionInput.setError(null);
        multiplierInput.setError(null);
        multiplicandInput.setError(null);

        Integer additionDigits = parseInteger(additionInput);
        Integer subtractionDigits = parseInteger(subtractionInput);
        Integer multiplierDigits = parseInteger(multiplierInput);
        Integer multiplicandDigits = parseInteger(multiplicandInput);

        boolean valid = true;
        valid &= validateIntegerInput(
                additionInput,
                additionDigits,
                QuestionConst.ADD_LEN_MIN,
                QuestionConst.ADD_LEN_MAX,
                "加法位数");
        valid &= validateIntegerInput(
                subtractionInput,
                subtractionDigits,
                QuestionConst.ADD_LEN_MIN,
                QuestionConst.ADD_LEN_MAX,
                "减法位数");
        valid &= validateIntegerInput(
                multiplierInput,
                multiplierDigits,
                QuestionConst.MUL_LEN_MIN,
                QuestionConst.MUL_LEN_MAX,
                "乘数1位数");
        valid &= validateIntegerInput(
                multiplicandInput,
                multiplicandDigits,
                QuestionConst.MUL_LEN_MIN,
                QuestionConst.MUL_LEN_MAX,
                "乘数2位数");
        if (!valid) {
            return false;
        }

        challengeSettingsManager.setMathAdditionDigits(additionDigits);
        challengeSettingsManager.setMathSubtractionDigits(subtractionDigits);
        challengeSettingsManager.setMathMultiplicationMultiplierDigits(multiplierDigits);
        challengeSettingsManager.setMathMultiplicationMultiplierTier(
                selectedMultiplicationTier(multiplierTierInput));
        challengeSettingsManager.setMathMultiplicationMultiplicandDigits(multiplicandDigits);
        challengeSettingsManager.setMathMultiplicationMultiplicandTier(
                selectedMultiplicationTier(multiplicandTierInput));
        return true;
    }

    private void bindMultiplicationTierInput(
            EditText digitsInput,
            AutoCompleteTextView tierInput,
            MultiplicationTier selectedTier) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                context,
                android.R.layout.simple_dropdown_item_1line,
                new ArrayList<>()) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView itemView = (TextView) super.getView(position, convertView, parent);
                itemView.setMinimumHeight(0);
                itemView.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dpToPx(28)));
                itemView.setPadding(itemView.getPaddingLeft(), 0, itemView.getPaddingRight(), 0);
                itemView.setGravity(Gravity.CENTER_VERTICAL);
                return itemView;
            }
        };
        tierInput.setAdapter(adapter);
        tierInput.setThreshold(0);
        tierInput.setTag(selectedTier == MultiplicationTier.UPPER_HALF ? 1 : 0);
        tierInput.setOnItemClickListener((parent, view, position, id) ->
                tierInput.setTag(position));
        tierInput.setOnFocusChangeListener((view, hasFocus) -> {
            if (hasFocus) {
                showMultiplicationTierMenu(tierInput);
            }
        });
        tierInput.setOnClickListener(view -> showMultiplicationTierMenu(tierInput));
        refreshMultiplicationTierLabels(digitsInput, tierInput, adapter);
        digitsInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                refreshMultiplicationTierLabels(digitsInput, tierInput, adapter);
            }
        });
    }

    private void showMultiplicationTierMenu(AutoCompleteTextView tierInput) {
        tierInput.post(() -> {
            int popupHeight = dpToPx(56);
            tierInput.setDropDownWidth(tierInput.getWidth());
            tierInput.setDropDownVerticalOffset(-tierInput.getHeight() - popupHeight);
            tierInput.showDropDown();
        });
    }

    private void refreshMultiplicationTierLabels(
            EditText digitsInput,
            AutoCompleteTextView tierInput,
            ArrayAdapter<String> adapter) {
        int selectedPosition = selectedMultiplicationTierPosition(tierInput);
        Integer digits = parseInteger(digitsInput);
        String lowerLabel = "";
        String upperLabel = "";
        if (digits != null
                && digits >= QuestionConst.MUL_LEN_MIN
                && digits <= QuestionConst.MUL_LEN_MAX) {
            int minimum = minimumMultiplicationValue(digits);
            int boundary = minimum * 3;
            int maximum = minimum * 10 - 1;
            lowerLabel = minimum + "~" + boundary;
            upperLabel = boundary + "~" + maximum;
        }
        adapter.clear();
        adapter.add(lowerLabel);
        adapter.add(upperLabel);
        tierInput.setText(adapter.getItem(selectedPosition), false);
    }

    private int minimumMultiplicationValue(int digits) {
        int value = 1;
        for (int i = 1; i < digits; i++) {
            value *= 10;
        }
        return value;
    }

    private int selectedMultiplicationTierPosition(AutoCompleteTextView tierInput) {
        return Integer.valueOf(1).equals(tierInput.getTag()) ? 1 : 0;
    }

    private MultiplicationTier selectedMultiplicationTier(AutoCompleteTextView tierInput) {
        return selectedMultiplicationTierPosition(tierInput) == 1
                ? MultiplicationTier.UPPER_HALF
                : MultiplicationTier.LOWER_HALF;
    }

    private boolean validateIntegerInput(
            EditText input,
            Integer value,
            int min,
            int max,
            String fieldName) {
        if (value == null) {
            showInputError(input, "请输入" + fieldName);
            return false;
        }
        if (value < min || value > max) {
            showInputError(input, "请输入 " + min + "-" + max + " 之间的数字");
            return false;
        }
        return true;
    }

    private void showInputError(EditText input, String message) {
        UiFeedback.showInputError(input, message);
    }

    /**
     * 显示悬浮窗额外显示日常提醒设置对话框
     */
    public void showFloatingStrictReminderDialog(Runnable onSettingChanged) {
        // 创建自定义布局
        android.widget.LinearLayout layout = new android.widget.LinearLayout(context);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.setPadding(dpToPx(20), dpToPx(6), dpToPx(20), dpToPx(16));

        // 添加说明文字
        android.widget.TextView messageText = new android.widget.TextView(context);
        messageText.setText("将在悬浮窗中间固定展示");
        messageText.setTextSize(14);
        messageText.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        messageText.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
        layout.addView(messageText);

        // 添加小间距
        android.view.View spacer = new android.view.View(context);
        spacer.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 16));
        layout.addView(spacer);

        // 添加输入框
        final EditText input = new EditText(context);
        // 设置输入长度限制为50
        input.setFilters(new InputFilter[] { new InputFilter.LengthFilter(50) });
        input.setHint(Const.DEFAULT_STRICT_REMINDER);
        input.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
        
        // 设置当前已保存的文字
        String currentReminder = appSettingsManager.getFloatingStrictReminder();
        if (!currentReminder.isEmpty()) {
            input.setText(currentReminder);
        }
        layout.addView(input);

        // 添加字体大小设置区域
        android.view.View fontSizeSpacer = new android.view.View(context);
        fontSizeSpacer.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 30));
        layout.addView(fontSizeSpacer);

        // 字体大小标题
        android.widget.TextView fontSizeTitle = new android.widget.TextView(context);
        fontSizeTitle.setText("字体大小: " + appSettingsManager.getFloatingStrictReminderFontSize() + "sp");
        fontSizeTitle.setTextSize(14);
        fontSizeTitle.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        fontSizeTitle.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
        layout.addView(fontSizeTitle);

        // 字体大小滑块
        Slider fontSizeSlider = new Slider(context);
        fontSizeSlider.setValueFrom(12);
        fontSizeSlider.setValueTo(32);
        fontSizeSlider.setStepSize(1);
        fontSizeSlider.setTickVisible(false);
        fontSizeSlider.setLabelBehavior(LabelFormatter.LABEL_GONE);
        fontSizeSlider.setValue(appSettingsManager.getFloatingStrictReminderFontSize());
        fontSizeSlider.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
        layout.addView(fontSizeSlider);

        // 监听字体大小变化
        fontSizeSlider.addOnChangeListener((slider, value, fromUser) -> {
            int fontSize = Math.round(value);
            fontSizeTitle.setText("字体大小: " + fontSize + "sp");
        });

        // 添加字体颜色设置区域
        final int[] selectedFontColor = {
                MottoColorUtils.normalizeOpaqueColor(
                        appSettingsManager.getFloatingStrictReminderFontColor())
        };
        addStrictReminderColorPicker(layout, input, fontSizeSlider, selectedFontColor);

        final android.app.AlertDialog[] dialogRef = new android.app.AlertDialog[1];
        addStrictReminderActionButtons(
                layout, dialogRef, input, fontSizeSlider, selectedFontColor, onSettingChanged);

        ScrollView scrollView = new ScrollView(context);
        scrollView.addView(layout, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(scrollView);
        dialogRef[0] = DialogHeaderHelper.createClosable(builder, "座右铭");
        dialogRef[0].show();
    }

    private void addStrictReminderActionButtons(
            LinearLayout parent,
            android.app.AlertDialog[] dialogRef,
            EditText input,
            Slider fontSizeSlider,
            int[] selectedFontColor,
            Runnable onSettingChanged) {
        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.END);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = (int) (20 * density);
        row.setLayoutParams(rowParams);

        Button cancelButton = new Button(context);
        cancelButton.setText("取消");
        cancelButton.setOnClickListener(v -> dialogRef[0].dismiss());
        row.addView(cancelButton);

        Button saveButton = new Button(context);
        saveButton.setText("保存");
        saveButton.setOnClickListener(v -> {
            String reminder = input.getText().toString().trim();
            int fontSize = Math.round(fontSizeSlider.getValue());
            int fontColor = MottoColorUtils.normalizeOpaqueColor(selectedFontColor[0]);
            appSettingsManager.setFloatingStrictReminder(reminder);
            appSettingsManager.setFloatingStrictReminderFontSize(fontSize);
            appSettingsManager.setFloatingStrictReminderFontColor(fontColor);
            if (onSettingChanged != null) {
                onSettingChanged.run();
            }
            dialogRef[0].dismiss();
            showStrictReminderSavedFeedback(reminder, fontSize);
        });
        row.addView(saveButton);
        parent.addView(row);
    }

    private void showStrictReminderSavedFeedback(String reminder, int fontSize) {
        if (reminder.isEmpty()) {
            UiFeedback.show(context, "已保存");
            return;
        }
        UiFeedback.show(context, "已保存日常提醒：" + reminder + "，字体大小：" + fontSize + "sp");
    }

    /**
     * 座右铭字体颜色候选（7 种常见颜色，红色为默认）
     */
    private static final int[] STRICT_REMINDER_FONT_COLORS = {
            0xFF000000, // 黑色
            AppSettingsManager.DEFAULT_STRICT_REMINDER_FONT_COLOR, // 红色（默认）
            0xFF399C3F, // 绿色
            0xFFE91E63, // 粉色
            0xFF9C27B0, // 紫色
            0xFF2196F3, // 蓝色
            0xFF3F51B5, // 靛蓝
    };

    /**
     * 在座右铭设置对话框中追加字体颜色选择区域。
     * 展示 7 个预设圆形色块 + 1 个自定义色块（点击色块或「自定义」文字可打开自由取色器），选中结果写回 selectedColor[0]。
     */
    private void addStrictReminderColorPicker(
            LinearLayout parent,
            EditText reminderInput,
            Slider fontSizeSlider,
            final int[] selectedColor) {
        float density = context.getResources().getDisplayMetrics().density;
        int swatchSize = (int) (26 * density);
        int swatchMargin = (int) (6 * density);
        int borderWidth = (int) (3 * density);

        View spacer = new View(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (8 * density)));
        parent.addView(spacer);

        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(context);
        title.setText("字体颜色");
        title.setTextSize(14);
        title.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        titleRow.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView hexReadout = new TextView(context);
        hexReadout.setTextSize(12);
        hexReadout.setTypeface(android.graphics.Typeface.MONOSPACE);
        hexReadout.setTextColor(ContextCompat.getColor(context, R.color.text_tertiary));
        LinearLayout.LayoutParams hexLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        hexLp.setMarginStart((int) (8 * density));
        titleRow.addView(hexReadout, hexLp);

        TextView customAction = new TextView(context);
        customAction.setText(R.string.motto_custom_color);
        customAction.setTextSize(13);
        customAction.setTextColor(ContextCompat.getColor(context, R.color.text_link));
        customAction.setPadding(
                (int) (8 * density),
                (int) (4 * density),
                (int) (2 * density),
                (int) (4 * density));
        titleRow.addView(customAction, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        parent.addView(titleRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final View[] swatches = new View[STRICT_REMINDER_FONT_COLORS.length];
        TextView customSwatch = new TextView(context);
        customSwatch.setGravity(Gravity.CENTER);
        customSwatch.setTextSize(16);
        customSwatch.setContentDescription(context.getString(R.string.motto_custom_color_title));

        TagFlowLayout flow = new TagFlowLayout(context, swatchMargin, swatchMargin);
        LinearLayout.LayoutParams flowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        flowParams.topMargin = swatchMargin;
        flow.setLayoutParams(flowParams);
        parent.addView(flow);

        Runnable refreshColorSelection = () -> {
            int current = MottoColorUtils.normalizeOpaqueColor(selectedColor[0]);
            boolean isPreset = MottoColorUtils.containsColor(STRICT_REMINDER_FONT_COLORS, current);
            for (int j = 0; j < swatches.length; j++) {
                boolean selected = MottoColorUtils.normalizeOpaqueColor(
                        STRICT_REMINDER_FONT_COLORS[j]) == current;
                swatches[j].setBackground(makeSwatchDrawable(
                        STRICT_REMINDER_FONT_COLORS[j], selected, borderWidth));
            }
            if (isPreset) {
                customSwatch.setText("+");
                customSwatch.setTextColor(0xFFFFFFFF);
                customSwatch.setShadowLayer(2f * density, 0f, 0f, 0xAA000000);
                customSwatch.setBackground(makeRainbowSwatchDrawable());
            } else {
                customSwatch.setText("");
                customSwatch.setShadowLayer(0f, 0f, 0f, 0);
                customSwatch.setBackground(makeSwatchDrawable(current, true, borderWidth));
            }
            hexReadout.setText(MottoColorUtils.formatHexColor(current));
        };

        View.OnClickListener openCustomPicker = v -> {
            String currentText = reminderInput != null
                    ? reminderInput.getText().toString().trim()
                    : "";
            int currentFontSizeSp = fontSizeSlider != null
                    ? Math.round(fontSizeSlider.getValue())
                    : appSettingsManager.getFloatingStrictReminderFontSize();
            MottoColorPickerDialog.show(
                    context,
                    selectedColor[0],
                    currentText,
                    currentFontSizeSp,
                    pickedColor -> {
                        selectedColor[0] = MottoColorUtils.normalizeOpaqueColor(pickedColor);
                        refreshColorSelection.run();
                    });
        };

        for (int i = 0; i < STRICT_REMINDER_FONT_COLORS.length; i++) {
            final int color = STRICT_REMINDER_FONT_COLORS[i];
            View swatch = new View(context);
            swatch.setLayoutParams(new TagFlowLayout.LayoutParams(swatchSize, swatchSize));
            swatch.setContentDescription(MottoColorUtils.formatHexColor(color));
            swatch.setOnClickListener(v -> {
                selectedColor[0] = MottoColorUtils.normalizeOpaqueColor(color);
                refreshColorSelection.run();
            });
            swatches[i] = swatch;
            flow.addView(swatch);
        }

        customSwatch.setLayoutParams(new TagFlowLayout.LayoutParams(swatchSize, swatchSize));
        customSwatch.setOnClickListener(openCustomPicker);
        customAction.setOnClickListener(openCustomPicker);
        flow.addView(customSwatch);

        refreshColorSelection.run();
    }

    private android.graphics.drawable.Drawable makeRainbowSwatchDrawable() {
        final int[] rainbowColors = {
                0xFFFF3B30,
                0xFFFFCC00,
                0xFF34C759,
                0xFF00C7BE,
                0xFF007AFF,
                0xFFAF52DE,
                0xFFFF2D55,
                0xFFFF3B30
        };
        final int borderColor = ContextCompat.getColor(context, R.color.swatch_border_unselected);
        final float borderStroke = Math.max(1f, context.getResources().getDisplayMetrics().density);
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint fillPaint =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Paint strokePaint =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

            {
                strokePaint.setStyle(android.graphics.Paint.Style.STROKE);
                strokePaint.setStrokeWidth(borderStroke);
                strokePaint.setColor(borderColor);
            }

            @Override
            public void draw(@androidx.annotation.NonNull android.graphics.Canvas canvas) {
                android.graphics.Rect b = getBounds();
                if (b.isEmpty()) {
                    return;
                }
                float cx = b.exactCenterX();
                float cy = b.exactCenterY();
                float radius = Math.min(b.width(), b.height()) / 2f - borderStroke / 2f;
                fillPaint.setShader(new android.graphics.SweepGradient(cx, cy, rainbowColors, null));
                canvas.drawCircle(cx, cy, radius, fillPaint);
                canvas.drawCircle(cx, cy, radius, strokePaint);
            }

            @Override
            public void setAlpha(int alpha) {
                fillPaint.setAlpha(alpha);
                strokePaint.setAlpha(alpha);
            }

            @Override
            public void setColorFilter(android.graphics.ColorFilter colorFilter) {
                fillPaint.setColorFilter(colorFilter);
                strokePaint.setColorFilter(colorFilter);
            }

            @Override
            public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }
        };
    }

    /**
     * 构造圆形色块背景：选中态描橙色边，未选中描浅灰细边。
     */
    private android.graphics.drawable.GradientDrawable makeSwatchDrawable(
            int color, boolean selected, int borderWidth) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(color);
        if (selected) {
            d.setStroke(borderWidth,
                    ContextCompat.getColor(context, R.color.option_chip_border_selected));
        } else {
            d.setStroke((int) (context.getResources().getDisplayMetrics().density),
                    ContextCompat.getColor(context, R.color.swatch_border_unselected));
        }
        return d;
    }

    /**
     * 展示答题记录弹窗：滚动列表按时间倒序展示算术 / 推理 / 混合题记录，有详情的行可点击查看详情。
     */
    public void showAnswerRecordsDialog() {
        View dialogView = LayoutInflater.from(context)
                .inflate(R.layout.dialog_answer_records, null);
        LinearLayout container = dialogView.findViewById(R.id.ll_answer_records);
        ScrollView scrollView = dialogView.findViewById(R.id.scroll_answer_records);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(dialogView)
                .setNegativeButton("清空", null)
                .setPositiveButton("关闭", null);
        final android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "答题记录");

        // 「清空」置于按钮栏左侧并标红，与右下角「关闭」同行；点击先弹二次确认。
        dialog.setOnShowListener(ignored -> {
            android.widget.Button clearButton =
                    dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
            clearButton.setTextColor(ContextCompat.getColor(context, R.color.status_danger));
            clearButton.setOnClickListener(v -> {
                android.app.AlertDialog.Builder confirmBuilder = new android.app.AlertDialog.Builder(context)
                        .setMessage("确定清空全部答题记录？此操作不可恢复。")
                        .setPositiveButton("清空", (d, w) -> {
                            new ChallengeRecordStore().clear();
                            new AnswerOverviewStore().clear();
                            dialog.dismiss();
                            showAnswerRecordsDialog();
                        })
                        .setNegativeButton("取消", null);
                DialogHeaderHelper.createClosable(confirmBuilder, "清空答题记录").show();
            });
        });

        // 弹窗打开期间持有的最近一次渲染的概况列表，用于检测数据变化后局部重绘
        final java.util.concurrent.atomic.AtomicReference<List<AnswerOverviewRecord>> lastRendered =
                new java.util.concurrent.atomic.AtomicReference<>(new AnswerOverviewStore().getRecords());
        renderAnswerRecords(container, lastRendered.get());

        // 定时检测新记录：答新题后返回弹窗，最新记录能及时出现，且保留滚动位置
        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable refreshRunnable = new Runnable() {
            @Override
            public void run() {
                if (!dialog.isShowing()) {
                    return;
                }
                List<AnswerOverviewRecord> latest = new AnswerOverviewStore().getRecords();
                if (!sameOverviewList(latest, lastRendered.get())) {
                    int scrollY = scrollView.getScrollY();
                    lastRendered.set(latest);
                    renderAnswerRecords(container, latest);
                    scrollView.post(() -> scrollView.scrollTo(0, scrollY));
                }
                handler.postDelayed(this, ANSWER_RECORDS_REFRESH_INTERVAL_MS);
            }
        };
        handler.postDelayed(refreshRunnable, ANSWER_RECORDS_REFRESH_INTERVAL_MS);
        dialog.setOnDismissListener(d -> handler.removeCallbacks(refreshRunnable));

        dialog.show();
    }

    /** 渲染记录列表：空态或表头 + 各行。 */
    private void renderAnswerRecords(
            LinearLayout container,
            List<AnswerOverviewRecord> overviews) {
        container.removeAllViews();
        List<AnswerRecordEntry> entries = collectAnswerRecordEntries(overviews);
        if (entries.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("暂无答题记录");
            empty.setTextColor(ContextCompat.getColor(context, R.color.text_tertiary));
            empty.setTextSize(15);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(36), 0, dp(36));
            container.addView(empty);
        } else {
            container.addView(buildRecordTableHeader());
            for (AnswerRecordEntry entry : entries) {
                container.addView(buildRecordTableRow(entry));
            }
        }
    }

    /** 两个概况列表是否一致（按时间倒序逐条比对概要字段），用于检测是否有新记录。 */
    private static boolean sameOverviewList(
            List<AnswerOverviewRecord> a, List<AnswerOverviewRecord> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            AnswerOverviewRecord x = a.get(i);
            AnswerOverviewRecord y = b.get(i);
            if (x.timestamp != y.timestamp
                    || !java.util.Objects.equals(x.type, y.type)
                    || x.passed != y.passed
                    || x.elapsedSeconds != y.elapsedSeconds) {
                return false;
            }
        }
        return true;
    }

    /** 汇总概况记录（列表来自概况库），按答题时间倒序合并；同时预取详情库，供点击行时展示完整详情。 */
    private List<AnswerRecordEntry> collectAnswerRecordEntries(List<AnswerOverviewRecord> overviews) {
        Map<Long, ChallengeRecord> challenges = new HashMap<>();
        for (ChallengeRecord record : new ChallengeRecordStore().getRecords()) {
            challenges.put(record.timestamp, record);
        }

        List<AnswerRecordEntry> entries = new ArrayList<>();
        for (AnswerOverviewRecord overview : overviews) {
            entries.add(new AnswerRecordEntry(overview, challenges.get(overview.timestamp)));
        }
        entries.sort((a, b) -> Long.compare(b.timestamp, a.timestamp));
        return entries;
    }

    /** 答题记录行封装：列表字段来自概况记录，详情字段可为空（超过详情保留期）。 */
    private static final class AnswerRecordEntry {
        final long timestamp;
        final String type;
        final int elapsedSeconds;
        final boolean passed;
        final ChallengeRecord challenge;

        AnswerRecordEntry(AnswerOverviewRecord overview, ChallengeRecord challenge) {
            this.timestamp = overview.timestamp;
            this.type = overview.type;
            this.elapsedSeconds = overview.elapsedSeconds;
            this.passed = overview.passed;
            this.challenge = challenge;
        }
    }

    /** 构造答题记录表头。 */
    private View buildRecordTableHeader() {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(8), dp(8), dp(8));
        header.setBackgroundColor(ContextCompat.getColor(context, R.color.record_table_header_bg));
        header.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        header.addView(buildTableHeaderCell("题型", 1));
        header.addView(buildTableHeaderCell("时间", 2));
        header.addView(buildTableHeaderCell("耗时", 1));
        header.addView(buildTableHeaderCell("结果", 1));
        header.addView(buildTableHeaderCell("题目", 1));
        return header;
    }

    /** 构造单行答题记录：按表头列宽填充单元格，点击弹出详情。 */
    private View buildRecordTableRow(final AnswerRecordEntry entry) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        row.setBackground(buildDayBackground(entry.timestamp));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(2);
        row.setLayoutParams(rowParams);

        row.addView(buildRecordTypeCell(entry));
        row.addView(buildTableCell(formatRecordTime(entry.timestamp), 2));
        TextView elapsedCell = buildTableCell(formatRecordElapsed(entry), 1);
        elapsedCell.setTextColor(ContextCompat.getColor(context, R.color.status_warning));
        row.addView(elapsedCell);
        row.addView(buildResultCell(entry));
        row.addView(buildRecordQuestionCell(entry));

        // 无完整详情（题目列 "-"）的概况行不可点击，不弹任何窗口
        if (entry.challenge != null) {
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> showRecordDetailDialog(entry));
        }
        return row;
    }

    /** 题目列：有完整详情显示「查看」文本（点击弹出详情），无详情显示 "-"。 */
    private View buildRecordQuestionCell(final AnswerRecordEntry entry) {
        if (entry.challenge == null) {
            return buildTableCell("-", 1);
        }
        TextView viewCell = buildTableCell("查看", 1);
        viewCell.setTextColor(ContextCompat.getColor(context, R.color.text_link));
        viewCell.setClickable(true);
        viewCell.setOnClickListener(v -> showRecordDetailDialog(entry));
        return viewCell;
    }

    /** 表格普通单元格：单行 + 居中 + 超长省略。 */
    private TextView buildTableCell(String text, int weight) {
        TextView cell = new TextView(context);
        cell.setText(text);
        cell.setTextSize(13);
        cell.setTextColor(ContextCompat.getColor(context, R.color.text_primary));
        cell.setSingleLine(true);
        cell.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cell.setGravity(Gravity.CENTER);
        cell.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, weight));
        return cell;
    }

    /** 表格表头单元格：加粗。 */
    private TextView buildTableHeaderCell(String text, int weight) {
        TextView cell = buildTableCell(text, weight);
        cell.setTextColor(ContextCompat.getColor(context, R.color.text_title));
        cell.setTypeface(cell.getTypeface(), android.graphics.Typeface.BOLD);
        return cell;
    }

    /** 题型列按内容使用稳定的深色文字，便于在记录列表中快速区分。 */
    private TextView buildRecordTypeCell(AnswerRecordEntry entry) {
        TextView cell = buildTableCell(formatRecordType(entry), 1);
        cell.setTextColor(recordTypeTextColor(entry.type));
        return cell;
    }

    private int recordTypeTextColor(String type) {
        if (AnswerOverviewRecord.TYPE_ARITHMETIC.equals(type)) {
            return ContextCompat.getColor(context, R.color.record_type_arithmetic);
        }
        if (AnswerOverviewRecord.TYPE_MIXED.equals(type)) {
            return ContextCompat.getColor(context, R.color.record_type_mixed);
        }
        // 推理题（含旧版本统一写成 challenge 的记录）
        return ContextCompat.getColor(context, R.color.record_type_reasoning);
    }

    private String formatRecordType(AnswerRecordEntry entry) {
        if (AnswerOverviewRecord.TYPE_ARITHMETIC.equals(entry.type)) {
            return "算术";
        }
        if (AnswerOverviewRecord.TYPE_MIXED.equals(entry.type)) {
            return "混合";
        }
        return "推理";
    }

    private String formatRecordTime(long timestamp) {
        return new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                .format(new java.util.Date(timestamp));
    }

    /** 耗时列：有计时数据显示 MM:SS，否则显示 "-"。 */
    private String formatRecordElapsed(AnswerRecordEntry entry) {
        if (entry.elapsedSeconds > 0) {
            return formatChallengeDuration(entry.elapsedSeconds);
        }
        return "-";
    }

    /** 结果列：答对显示 √，答错显示 ×。 */
    private View buildResultCell(AnswerRecordEntry entry) {
        boolean passed = entry.passed;
        TextView symbol = new TextView(context);
        symbol.setText(passed ? "√" : "×");
        symbol.setTextSize(15);
        symbol.setTypeface(symbol.getTypeface(), android.graphics.Typeface.BOLD);
        symbol.setTextColor(ContextCompat.getColor(
                context, passed ? R.color.provider_status_success : R.color.status_danger));
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(ContextCompat.getColor(
                context, passed ? R.color.record_result_pass_bg : R.color.record_result_fail_bg));
        bg.setCornerRadius(dp(6));
        symbol.setBackground(bg);
        symbol.setPadding(dp(7), dp(2), dp(7), dp(2));

        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setGravity(Gravity.CENTER);
        wrapper.addView(symbol);
        wrapper.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return wrapper;
    }

    /** 表格行浅色背景色组，同一整天用同色、相邻不同天交替。 */
    private static final int[] RECORD_DAY_BG_COLOR_RES = {
            R.color.record_day_bg_1,
            R.color.record_day_bg_2,
            R.color.record_day_bg_3,
            R.color.record_day_bg_4,
            R.color.record_day_bg_5,
    };

    private android.graphics.drawable.GradientDrawable buildDayBackground(long timestamp) {
        java.util.Calendar calendar = java.util.Calendar.getInstance();
        calendar.setTimeInMillis(timestamp);
        calendar.set(java.util.Calendar.HOUR_OF_DAY, 0);
        calendar.set(java.util.Calendar.MINUTE, 0);
        calendar.set(java.util.Calendar.SECOND, 0);
        calendar.set(java.util.Calendar.MILLISECOND, 0);
        long dayIndex = calendar.getTimeInMillis() / (24 * 60 * 60 * 1000L);
        int color = ContextCompat.getColor(
                context,
                RECORD_DAY_BG_COLOR_RES[(int) Math.floorMod(dayIndex, RECORD_DAY_BG_COLOR_RES.length)]);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(12));
        return bg;
    }

    /** 答题记录使用的完整耗时格式：MM:SS。 */
    private static String formatChallengeDuration(int elapsedSeconds) {
        return DateUtils.formatChallengeDurationFull(elapsedSeconds);
    }

    /** 点击表格行弹出完整答题详情；仅对有完整详情的记录生效（题目列 "-" 的行不可点击）。 */
    private void showRecordDetailDialog(final AnswerRecordEntry entry) {
        ChallengeRecord r = entry.challenge;
        if (r == null) {
            return;
        }
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(6), dp(20), dp(18));

        int lineSp = resolveRecordDetailLineSp(entry.type);
        content.addView(buildRecordLine("【耗时】"
                + (r.elapsedSeconds > 0 ? formatChallengeDuration(r.elapsedSeconds) : "-"),
                lineSp, ContextCompat.getColor(context, R.color.text_primary), 0));
        content.addView(buildRecordLine("【结果】" + (r.passed ? "√" : "×"), lineSp,
                ContextCompat.getColor(context,
                        r.passed ? R.color.provider_status_success : R.color.status_danger), 0));
        content.addView(buildRecordLine("【完整题干】 " + r.question,
                lineSp, ContextCompat.getColor(context, R.color.text_primary), 0));
        if (!r.passed) {
            content.addView(buildRecordLine("【我的答案】 " + r.userAnswer,
                    lineSp, ContextCompat.getColor(context, R.color.text_primary), 0));
        }
        content.addView(buildRecordLine("【正确答案】 " + r.correctAnswer,
                lineSp, ContextCompat.getColor(context, R.color.text_primary), 0));

        ScrollView scrollView = new ScrollView(context);
        scrollView.addView(content);
        scrollView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, dp(400)));

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(scrollView);
        DialogHeaderHelper.createClosable(builder, "答题详情").show();
    }

    static int resolveRecordDetailLineSp(String recordType) {
        return AnswerOverviewRecord.TYPE_ARITHMETIC.equals(recordType) ? 14 : 13;
    }

    private TextView buildRecordLine(String text, int sp, int color, int maxLines) {
        TextView tv = new TextView(context);
        tv.setText(text == null ? "" : text);
        tv.setTextColor(color);
        tv.setTextSize(sp);
        tv.setLineSpacing(0f, 1.15f);
        if (maxLines > 0) {
            tv.setMaxLines(maxLines);
            tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        return tv;
    }

    private int dp(int value) {
        return (int) (context.getResources().getDisplayMetrics().density * value);
    }

    /**
     * 返回「延迟答题」状态摘要：启用时为如「5 秒」，关闭时为「已关闭」。
     */
    public String getChallengeShowDelaySummaryText() {
        return challengeSettingsManager.isChallengeShowDelayEnabled()
                ? context.getString(R.string.duration_seconds,
                        challengeSettingsManager.getChallengeShowDelaySeconds())
                : context.getString(R.string.wechat_block_delay_disabled);
    }

    /**
     * 「延迟答题」设置弹窗：开关 + 3 个并排预设（5/10/20 秒）+ 自定义秒数输入（3-60 秒）。
     */
    public void showChallengeShowDelayDialog(@Nullable Runnable onSettingChanged) {
        showDelaySecondsDialog(
                R.string.challenge_show_delay,
                R.string.challenge_show_delay_note,
                R.string.challenge_show_delay_enable,
                ChallengeSettingsManager.getChallengeShowDelayOptions(),
                ChallengeSettingsManager.CHALLENGE_SHOW_DELAY_MIN_SECONDS,
                ChallengeSettingsManager.CHALLENGE_SHOW_DELAY_MAX_SECONDS,
                challengeSettingsManager.isChallengeShowDelayEnabled(),
                challengeSettingsManager.getChallengeShowDelaySeconds(),
                enabled -> {
                    challengeSettingsManager.setChallengeShowDelayEnabled(enabled);
                    if (onSettingChanged != null) {
                        onSettingChanged.run();
                    }
                },
                delay -> {
                    challengeSettingsManager.setChallengeShowDelaySeconds(delay);
                    if (onSettingChanged != null) {
                        onSettingChanged.run();
                    }
                });
    }

    /**
     * 通用延迟秒数设置弹窗：顶部标题+说明、启用开关、并排预设单选（点选即存即关）、自定义秒数输入。
     */
    public void showDelaySecondsDialog(
            int titleRes,
            int noteRes,
            int enableLabelRes,
            int[] delays,
            int minCustomSeconds,
            int maxCustomSeconds,
            boolean initialEnabled,
            int checkedDelay,
            Consumer<Boolean> onToggleChanged,
            IntConsumer onDelaySelected) {
        int padH = dp(24);

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padH, dp(2), padH, 0);

        LinearLayout switchRow = new LinearLayout(context);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView switchLabel = new TextView(context);
        switchLabel.setText(enableLabelRes);
        switchLabel.setTextSize(16);
        switchLabel.setTextColor(ContextCompat.getColor(context, R.color.text_primary));
        switchRow.addView(switchLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ToggleButton enableToggle = new ToggleButton(context);
        enableToggle.setBackgroundResource(R.drawable.toggle_switch_background_large);
        enableToggle.setMinWidth(0);
        enableToggle.setMinimumWidth(0);
        enableToggle.setMinHeight(0);
        enableToggle.setMinimumHeight(0);
        enableToggle.setPadding(0, 0, 0, 0);
        enableToggle.setTextOn("");
        enableToggle.setTextOff("");
        enableToggle.setChecked(initialEnabled);
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(dp(46), dp(22));
        toggleParams.setMarginStart(dp(12));
        switchRow.addView(enableToggle, toggleParams);
        content.addView(switchRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        // 第二行：预设选项并排
        LinearLayout presetRow = new LinearLayout(context);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setGravity(Gravity.CENTER_VERTICAL);

        android.app.AlertDialog[] dialogHolder = new android.app.AlertDialog[1];
        RadioButton[] buttons = new RadioButton[delays.length];
        RadioButton customRadio = new RadioButton(context);
        EditText customInput = new EditText(context);

        boolean matchedPreset = false;
        for (int i = 0; i < delays.length; i++) {
            RadioButton button = new RadioButton(context);
            button.setId(View.generateViewId());
            button.setText(context.getString(R.string.duration_seconds, delays[i]));
            button.setTextSize(15);
            button.setSingleLine(true);
            boolean isCurrent = delays[i] == checkedDelay;
            button.setChecked(isCurrent);
            if (isCurrent) {
                matchedPreset = true;
            }
            buttons[i] = button;
            presetRow.addView(button, new LinearLayout.LayoutParams(
                    0, dp(44), 1f));
        }
        content.addView(presetRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 第三行：换行输入其他值
        LinearLayout customRow = new LinearLayout(context);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        customRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams customRowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        customRowParams.topMargin = dp(6);

        customRadio.setId(View.generateViewId());
        customRadio.setText("其他");
        customRadio.setTextSize(15);
        customRadio.setChecked(!matchedPreset);
        customRow.addView(customRadio, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        customInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        customInput.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(3)});
        customInput.setSingleLine(true);
        customInput.setGravity(Gravity.CENTER);
        customInput.setTextSize(15);
        customInput.setHint(minCustomSeconds + "-" + maxCustomSeconds);
        customInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        if (!matchedPreset) {
            customInput.setText(String.valueOf(checkedDelay));
            customInput.setSelection(customInput.length());
        }
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                dp(64), ViewGroup.LayoutParams.WRAP_CONTENT);
        inputParams.setMarginStart(dp(8));
        customRow.addView(customInput, inputParams);

        TextView unitLabel = new TextView(context);
        unitLabel.setText("秒");
        unitLabel.setTextSize(13);
        unitLabel.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        LinearLayout.LayoutParams unitParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unitParams.setMarginStart(dp(4));
        customRow.addView(unitLabel, unitParams);
        content.addView(customRow, customRowParams);

        Runnable selectCustom = () -> {
            for (RadioButton b : buttons) {
                b.setChecked(false);
            }
            customRadio.setChecked(true);
        };

        for (int i = 0; i < delays.length; i++) {
            final int index = i;
            final int delay = delays[i];
            buttons[i].setOnClickListener(v -> {
                for (int j = 0; j < buttons.length; j++) {
                    buttons[j].setChecked(j == index);
                }
                customRadio.setChecked(false);
                customInput.setError(null);
                onDelaySelected.accept(delay);
                if (dialogHolder[0] != null) {
                    dialogHolder[0].dismiss();
                }
            });
        }

        customRadio.setOnClickListener(v -> {
            selectCustom.run();
            customInput.requestFocus();
        });
        customInput.setOnClickListener(v -> selectCustom.run());
        customInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                selectCustom.run();
            }
        });
        customInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (s.length() > 0 && !customRadio.isChecked()) {
                    selectCustom.run();
                }
            }
        });

        Runnable refreshOptions = () -> {
            boolean enabled = enableToggle.isChecked();
            for (RadioButton button : buttons) {
                button.setEnabled(enabled);
            }
            customRadio.setEnabled(enabled);
            customInput.setEnabled(enabled);
            if (!enabled) {
                customInput.clearFocus();
                customInput.setError(null);
            }
            float alpha = enabled ? 1f : 0.4f;
            presetRow.setAlpha(alpha);
            customRow.setAlpha(alpha);
        };
        refreshOptions.run();
        enableToggle.setOnCheckedChangeListener((button, isChecked) -> {
            refreshOptions.run();
            onToggleChanged.accept(isChecked);
        });

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setView(content)
                .setPositiveButton("确定", null)
                .setNegativeButton("关闭", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(
                builder,
                context.getString(titleRes),
                context.getString(noteRes));
        dialogHolder[0] = dialog;

        dialog.setOnShowListener(ignored -> {
            Button positiveButton = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
            positiveButton.setOnClickListener(v -> {
                if (!enableToggle.isChecked() || !customRadio.isChecked()) {
                    dialog.dismiss();
                    return;
                }
                customInput.setError(null);
                String raw = customInput.getText().toString().trim();
                Integer parsed = null;
                if (!raw.isEmpty()) {
                    try {
                        parsed = Integer.parseInt(raw);
                    } catch (NumberFormatException ignoredNumber) {
                        parsed = null;
                    }
                }
                if (parsed == null || parsed < minCustomSeconds || parsed > maxCustomSeconds) {
                    showInputError(
                            customInput,
                            "请输入 " + minCustomSeconds + "-" + maxCustomSeconds + " 之间的数字");
                    return;
                }
                onDelaySelected.accept(parsed);
                dialog.dismiss();
            });
            customInput.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    positiveButton.performClick();
                    return true;
                }
                return false;
            });
        });

        dialog.show();
    }

}
