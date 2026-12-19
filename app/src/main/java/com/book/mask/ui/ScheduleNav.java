package com.book.mask.ui;

import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.TextView;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.book.mask.R;
import com.book.mask.floating.FloatService;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.personalize.ScheduleConfig;
import com.book.mask.personalize.ScheduleManager;
import com.book.mask.personalize.ScheduleRule;
import com.book.mask.util.DateUtils;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 「模式」导航页。
 *
 * <p>极简布局：顶部「免答题」入口卡 + 「全天 / 指定时段」Tab 切换 + 对应状态卡/独立时段卡片
 * （点开滚轮编辑、长按删除）；顶部 Tab 仅控制当前浏览视图，模式启用状态及规则变更均立即生效。
 * 同时开启的时段不允许在整周时间轴上重叠（关闭的备用时段不受限）；开启冲突时段时自动关闭重叠的旧时段。
 * 首次启用指定时段免验证；后续减少防沉迷总时长或放宽 24 小时内管控须立即答对 1 道最高难度算术题。
 */
public class ScheduleNav extends Fragment {

    private static final long STATUS_REFRESH_INTERVAL_MS = 10_000L;
    private static final long LEISURE_COUNTDOWN_REFRESH_INTERVAL_MS = 1_000L;
    private static final int MINUTE_STEP = 5;
    private static final String[] SHORT_DAY_LABELS = {"一", "二", "三", "四", "五", "六", "日"};

    private final Handler statusHandler = new Handler(Looper.getMainLooper());
    private final Runnable statusRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshStatusSummary();
            statusHandler.postDelayed(this, STATUS_REFRESH_INTERVAL_MS);
        }
    };
    private final Handler leisureCountdownHandler = new Handler(Looper.getMainLooper());
    private final Runnable leisureCountdownTick = this::updateLeisureCountdown;

    private ScheduleManager scheduleManager;
    private LeisureTimeManager leisureTimeManager;
    private SettingsDialogManager settingsDialogManager;
    private boolean viewingCustomTab = false;
    private boolean updatingModeToggle = false;

    private MaterialButtonToggleGroup toggleMode;
    private TextView tvStatusSummary;
    private View customInactiveBar;
    private MaterialButton btnEnableCustomMode;
    private View allDayCard;
    private TextView tvAllDaySubtitle;
    private TextView tvAllDayEnabledBadge;
    private MaterialButton btnEnableAllDayMode;
    private View rulesSection;
    private TextView tvEmptyRules;
    private LinearLayout rulesContainer;
    private View btnAddRule;
    private TextView tvLeisureCountdown;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_schedule, container, false);
        scheduleManager = new ScheduleManager(requireContext());
        leisureTimeManager = new LeisureTimeManager(requireContext());
        settingsDialogManager = new SettingsDialogManager(
                requireContext(), new RelaxManager(requireContext()));

        toggleMode = view.findViewById(R.id.toggle_schedule_mode);
        tvStatusSummary = view.findViewById(R.id.tv_schedule_status_summary);
        customInactiveBar = view.findViewById(R.id.ll_custom_inactive_bar);
        btnEnableCustomMode = view.findViewById(R.id.btn_enable_custom_mode);
        allDayCard = view.findViewById(R.id.card_schedule_all_day);
        tvAllDaySubtitle = view.findViewById(R.id.tv_all_day_status_subtitle);
        tvAllDayEnabledBadge = view.findViewById(R.id.tv_all_day_enabled_badge);
        btnEnableAllDayMode = view.findViewById(R.id.btn_enable_all_day_mode);
        rulesSection = view.findViewById(R.id.ll_schedule_rules_section);
        tvEmptyRules = view.findViewById(R.id.tv_schedule_empty_rules);
        rulesContainer = view.findViewById(R.id.ll_schedule_rules_container);
        btnAddRule = view.findViewById(R.id.btn_add_schedule_rule);
        tvLeisureCountdown = view.findViewById(R.id.tv_leisure_time_countdown);

        viewingCustomTab = scheduleManager.isScheduleModeEnabled();
        bindListeners(view);
        renderAll();
        return view;
    }

    private static List<ScheduleRule> copyRules(List<ScheduleRule> source) {
        List<ScheduleRule> copy = new ArrayList<>();
        if (source != null) {
            for (ScheduleRule rule : source) {
                if (rule != null) {
                    copy.add(new ScheduleRule(rule));
                }
            }
        }
        return copy;
    }

    private void bindListeners(View view) {
        toggleMode.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked || updatingModeToggle) {
                return;
            }
            viewingCustomTab = (checkedId == R.id.btn_mode_custom);
            renderAllDaySection();
            rulesSection.setVisibility(viewingCustomTab ? View.VISIBLE : View.GONE);
            refreshStatusSummary();
        });

        btnEnableAllDayMode.setOnClickListener(v -> {
            ScheduleConfig committed = scheduleManager.getCommittedConfig();
            if (!committed.isScheduleModeEnabled()) {
                return;
            }
            submitConfig(
                    new ScheduleConfig(false, committed.getRules()),
                    "已切换为全天管控",
                    this::renderAll);
        });

        btnEnableCustomMode.setOnClickListener(v -> {
            ScheduleConfig committed = scheduleManager.getCommittedConfig();
            List<ScheduleRule> candidateRules = copyRules(committed.getRules());
            int autoDisabled = 0;
            for (int i = 0; i < candidateRules.size(); i++) {
                if (candidateRules.get(i).isEnabled()) {
                    autoDisabled += ScheduleManager.disableOverlappingEnabledRules(candidateRules, i);
                }
            }
            String message = autoDisabled > 0
                    ? "指定时段已生效，已自动关闭重叠时段"
                    : "指定时段已生效";
            submitConfig(new ScheduleConfig(true, candidateRules), message, this::renderAll);
        });

        btnAddRule.setOnClickListener(v -> {
            List<ScheduleRule> currentRules = scheduleManager.getRules();
            if (currentRules.size() >= ScheduleManager.MAX_RULES) {
                UiFeedback.show(requireContext(), "最多添加 " + ScheduleManager.MAX_RULES + " 个时段");
                return;
            }
            ScheduleRule newRule = new ScheduleRule(
                    UUID.randomUUID().toString(),
                    ScheduleRule.DEFAULT_START_MINUTE,
                    ScheduleRule.DEFAULT_END_MINUTE,
                    ScheduleManager.suggestDefaultDaysMask(currentRules),
                    true);
            showRuleEditDialog(newRule, -1);
        });

        view.findViewById(R.id.btn_leisure_time).setOnClickListener(v ->
                settingsDialogManager.showLeisureTimeDialog(getViewLifecycleOwner()));
    }

    private void renderAll() {
        updatingModeToggle = true;
        toggleMode.check(viewingCustomTab ? R.id.btn_mode_custom : R.id.btn_mode_all_day);
        updatingModeToggle = false;
        renderAllDaySection();
        refreshStatusSummary();
        renderRulesSection();
    }

    private void renderAllDaySection() {
        allDayCard.setVisibility(viewingCustomTab ? View.GONE : View.VISIBLE);
        if (viewingCustomTab) {
            return;
        }
        boolean allDayActive = !scheduleManager.isScheduleModeEnabled();
        if (allDayActive) {
            tvAllDaySubtitle.setText("全天 24 小时防沉迷生效中");
            tvAllDaySubtitle.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.provider_status_success));
            tvAllDayEnabledBadge.setVisibility(View.VISIBLE);
            btnEnableAllDayMode.setVisibility(View.GONE);
        } else {
            tvAllDaySubtitle.setText("全天 24 小时防沉迷");
            tvAllDaySubtitle.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.text_secondary));
            tvAllDayEnabledBadge.setVisibility(View.GONE);
            btnEnableAllDayMode.setVisibility(View.VISIBLE);
        }
    }

    private void refreshStatusSummary() {
        if (!isAdded() || tvStatusSummary == null || customInactiveBar == null) {
            return;
        }
        if (!viewingCustomTab) {
            customInactiveBar.setVisibility(View.GONE);
            if (scheduleManager.isScheduleModeEnabled()) {
                tvStatusSummary.setText("未启用 · 当前为指定时段模式");
                tvStatusSummary.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.text_secondary));
                tvStatusSummary.setVisibility(View.VISIBLE);
            } else {
                tvStatusSummary.setVisibility(View.GONE);
            }
            return;
        }
        if (!scheduleManager.isScheduleModeEnabled()) {
            if (scheduleManager.getRules().isEmpty()) {
                customInactiveBar.setVisibility(View.GONE);
                tvStatusSummary.setText("未启用 · 添加时段后生效");
                tvStatusSummary.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.text_secondary));
                tvStatusSummary.setVisibility(View.VISIBLE);
            } else {
                tvStatusSummary.setVisibility(View.GONE);
                customInactiveBar.setVisibility(View.VISIBLE);
            }
            return;
        }
        customInactiveBar.setVisibility(View.GONE);
        long now = System.currentTimeMillis();
        boolean effective = scheduleManager.isEffectiveScheduleModeEnabled();
        boolean active = scheduleManager.isAntiAddictionActiveAt(now);
        tvStatusSummary.setText(scheduleManager.formatActiveStatusSummary(now));
        tvStatusSummary.setTextColor(ContextCompat.getColor(
                requireContext(),
                (effective && active) ? R.color.provider_status_success : R.color.text_secondary));
        tvStatusSummary.setVisibility(View.VISIBLE);
    }

    private void renderRulesSection() {
        rulesSection.setVisibility(viewingCustomTab ? View.VISIBLE : View.GONE);
        rulesContainer.removeAllViews();

        List<ScheduleRule> rules = scheduleManager.getRules();
        if (rules.isEmpty()) {
            tvEmptyRules.setVisibility(View.VISIBLE);
        } else {
            tvEmptyRules.setVisibility(View.GONE);
            LayoutInflater inflater = LayoutInflater.from(requireContext());
            for (int i = 0; i < rules.size(); i++) {
                final int index = i;
                ScheduleRule rule = rules.get(i);
                View card = inflater.inflate(R.layout.item_schedule_rule, rulesContainer, false);

                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) card.getLayoutParams();
                lp.topMargin = i == 0 ? 0 : dp(12);

                TextView tvTimeRange = card.findViewById(R.id.tv_rule_time_range);
                TextView tvDaysSummary = card.findViewById(R.id.tv_rule_days_summary);
                ToggleButton toggle = card.findViewById(R.id.toggle_rule_enabled);

                tvTimeRange.setText(rule.formatTimeRange());
                tvDaysSummary.setText(rule.formatDaysSummary());
                applyCardAlpha(tvTimeRange, tvDaysSummary, rule.isEnabled());

                toggle.setOnCheckedChangeListener(null);
                toggle.setChecked(rule.isEnabled());
                toggle.setOnCheckedChangeListener((buttonView, isChecked) ->
                        handleRuleToggle(index, isChecked));

                card.setOnClickListener(v ->
                        showRuleEditDialog(new ScheduleRule(rule), index));
                card.setOnLongClickListener(v -> {
                    confirmDeleteRule(index, rule);
                    return true;
                });

                rulesContainer.addView(card);
            }
        }

        btnAddRule.setVisibility(
                rules.size() < ScheduleManager.MAX_RULES ? View.VISIBLE : View.GONE);
    }

    private void handleRuleToggle(int index, boolean isChecked) {
        ScheduleConfig committed = scheduleManager.getCommittedConfig();
        List<ScheduleRule> candidateRules = copyRules(committed.getRules());
        if (index < 0 || index >= candidateRules.size()) {
            renderAll();
            return;
        }
        candidateRules.get(index).setEnabled(isChecked);
        int autoDisabled = 0;
        if (isChecked) {
            autoDisabled = ScheduleManager.disableOverlappingEnabledRules(candidateRules, index);
        }
        boolean targetModeEnabled = committed.isScheduleModeEnabled();
        ScheduleConfig candidateConfig = new ScheduleConfig(targetModeEnabled, candidateRules);
        String message;
        if (!targetModeEnabled) {
            if (autoDisabled > 0) {
                message = "已自动关闭重叠时段";
            } else {
                message = isChecked ? "已开启时段（启用指定时段后生效）" : "已关闭时段";
            }
        } else if (!candidateConfig.hasEffectiveSchedule()) {
            message = "未开启时段，当前按全天管控";
        } else if (autoDisabled > 0) {
            message = "已开启时段，并自动关闭重叠时段";
        } else {
            message = isChecked ? "已开启时段" : "已关闭时段";
        }
        submitConfig(candidateConfig, message, this::renderAll);
    }

    private void applyCardAlpha(TextView timeRange, TextView daysSummary, boolean enabled) {
        float alpha = enabled ? 1f : 0.4f;
        timeRange.setAlpha(alpha);
        daysSummary.setAlpha(alpha);
    }

    private void confirmDeleteRule(int index, ScheduleRule rule) {
        new AlertDialog.Builder(requireContext())
                .setTitle("删除时段")
                .setMessage(rule.formatTimeRange() + "（" + rule.formatDaysSummary() + "），确定删除？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> deleteRuleAt(index))
                .show();
    }

    private void deleteRuleAt(int index) {
        ScheduleConfig committed = scheduleManager.getCommittedConfig();
        List<ScheduleRule> candidateRules = copyRules(committed.getRules());
        if (index < 0 || index >= candidateRules.size()) {
            renderAll();
            return;
        }
        candidateRules.remove(index);
        ScheduleConfig candidateConfig = new ScheduleConfig(committed.isScheduleModeEnabled(), candidateRules);
        String message = (committed.isScheduleModeEnabled() && !candidateConfig.hasEffectiveSchedule())
                ? "已删除时段（当前按全天管控）"
                : "已删除时段";
        submitConfig(candidateConfig, message, this::renderAll);
    }

    private void showRuleEditDialog(ScheduleRule editingRule, int replaceIndex) {
        View dialogView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_schedule_rule_edit, null);

        NumberPicker npStartHour = dialogView.findViewById(R.id.np_start_hour);
        NumberPicker npStartMinute = dialogView.findViewById(R.id.np_start_minute);
        NumberPicker npEndHour = dialogView.findViewById(R.id.np_end_hour);
        NumberPicker npEndMinute = dialogView.findViewById(R.id.np_end_minute);
        TextView tvEndLabel = dialogView.findViewById(R.id.tv_end_time_label);
        TextView tvRepeatSummary = dialogView.findViewById(R.id.tv_repeat_summary);
        TextView tvError = dialogView.findViewById(R.id.tv_rule_edit_error);
        LinearLayout dayChipsRow = dialogView.findViewById(R.id.ll_day_chips_row);

        setupHourPicker(npStartHour);
        setupMinutePicker(npStartMinute);
        setupHourPicker(npEndHour);
        setupMinutePicker(npEndMinute);

        setPickerTime(npStartHour, npStartMinute, editingRule.getStartMinuteOfDay());
        setPickerTime(npEndHour, npEndMinute, editingRule.getEndMinuteOfDay());

        final TextView[] dayChips = new TextView[7];
        Runnable syncLabels = () -> {
            int startMin = npStartHour.getValue() * 60 + npStartMinute.getValue() * MINUTE_STEP;
            int endMin = npEndHour.getValue() * 60 + npEndMinute.getValue() * MINUTE_STEP;
            editingRule.setStartMinuteOfDay(startMin);
            editingRule.setEndMinuteOfDay(endMin);

            boolean crossMidnight = endMin < startMin;
            tvEndLabel.setText(crossMidnight ? "结束（次日）" : "结束");

            tvRepeatSummary.setText(editingRule.formatDaysSummary());
            for (int i = 0; i < 7; i++) {
                styleDayChip(dayChips[i], editingRule.isDaySelected(i));
            }
        };

        NumberPicker.OnValueChangeListener pickerListener = (picker, oldVal, newVal) -> {
            tvError.setVisibility(View.GONE);
            syncLabels.run();
        };
        npStartHour.setOnValueChangedListener(pickerListener);
        npStartMinute.setOnValueChangedListener(pickerListener);
        npEndHour.setOnValueChangedListener(pickerListener);
        npEndMinute.setOnValueChangedListener(pickerListener);

        for (int i = 0; i < 7; i++) {
            final int dayIndex = i;
            TextView chip = new TextView(requireContext());
            chip.setText(SHORT_DAY_LABELS[i]);
            chip.setTextSize(13);
            chip.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1f);
            if (i > 0) {
                lp.setMarginStart(dp(5));
            }
            chip.setOnClickListener(v -> {
                int mask = editingRule.getDaysOfWeekMask() ^ (1 << dayIndex);
                editingRule.setDaysOfWeekMask(mask);
                tvError.setVisibility(View.GONE);
                syncLabels.run();
            });
            dayChips[i] = chip;
            dayChipsRow.addView(chip, lp);
        }

        syncLabels.run();

        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext())
                .setTitle(replaceIndex >= 0 ? "编辑时段" : "添加时段")
                .setView(dialogView)
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null);
        if (replaceIndex >= 0) {
            builder.setNeutralButton("删除", (d, w) -> deleteRuleAt(replaceIndex));
        }

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            if (replaceIndex >= 0) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                        .setTextColor(ContextCompat.getColor(requireContext(), R.color.status_danger));
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                syncLabels.run();
                ScheduleConfig committed = scheduleManager.getCommittedConfig();
                List<ScheduleRule> currentRules = copyRules(committed.getRules());
                if (editingRule.getDurationMinutes() == 0) {
                    tvError.setText("开始与结束时间不能相同，全天生效请选择「全天」");
                    tvError.setVisibility(View.VISIBLE);
                    return;
                }
                if (editingRule.getDurationMinutes() < ScheduleRule.MIN_DURATION_MINUTES) {
                    tvError.setText("单段时长至少 " + ScheduleRule.MIN_DURATION_MINUTES + " 分钟");
                    tvError.setVisibility(View.VISIBLE);
                    return;
                }
                if (!editingRule.hasAnyDaySelected()) {
                    tvError.setText("请至少选择一天");
                    tvError.setVisibility(View.VISIBLE);
                    return;
                }
                if (hasDuplicateTimeRange(currentRules, editingRule, replaceIndex)) {
                    tvError.setText("已存在相同时段，可直接点击原卡片修改");
                    tvError.setVisibility(View.VISIBLE);
                    return;
                }
                if (editingRule.isEnabled()) {
                    ScheduleRule conflict = ScheduleManager.findFirstOverlappingEnabledRule(
                            currentRules, editingRule, replaceIndex);
                    if (conflict != null) {
                        tvError.setText("与已开启的「"
                                + conflict.formatTimeRange()
                                + "（" + conflict.formatDaysSummary()
                                + "）」时间重叠，请调整时间或重复日期");
                        tvError.setVisibility(View.VISIBLE);
                        return;
                    }
                }
                boolean wasEmpty = currentRules.isEmpty();
                List<ScheduleRule> candidateRules = copyRules(currentRules);
                if (replaceIndex >= 0 && replaceIndex < candidateRules.size()) {
                    candidateRules.set(replaceIndex, new ScheduleRule(editingRule));
                } else {
                    candidateRules.add(new ScheduleRule(editingRule));
                }

                boolean targetModeEnabled;
                String message;
                Runnable cancelCallback = this::renderAll;
                if (committed.isScheduleModeEnabled()) {
                    targetModeEnabled = true;
                    message = replaceIndex >= 0 ? "已更新时段" : "已添加时段";
                } else if (wasEmpty) {
                    targetModeEnabled = true;
                    message = "指定时段已生效";
                    cancelCallback = () -> {
                        scheduleManager.commitConfig(new ScheduleConfig(false, candidateRules));
                        renderAll();
                    };
                } else {
                    targetModeEnabled = false;
                    message = replaceIndex >= 0
                            ? "已更新时段（启用指定时段后生效）"
                            : "已添加时段（启用指定时段后生效）";
                }

                dialog.dismiss();
                submitConfig(
                        new ScheduleConfig(targetModeEnabled, candidateRules),
                        message,
                        cancelCallback);
            });
        });
        dialog.show();
    }

    private static boolean hasDuplicateTimeRange(List<ScheduleRule> rules,
                                                 ScheduleRule candidate,
                                                 int ignoreIndex) {
        for (int i = 0; i < rules.size(); i++) {
            if (i == ignoreIndex) {
                continue;
            }
            ScheduleRule existing = rules.get(i);
            if (existing.getStartMinuteOfDay() == candidate.getStartMinuteOfDay()
                    && existing.getEndMinuteOfDay() == candidate.getEndMinuteOfDay()) {
                return true;
            }
        }
        return false;
    }

    private void setupHourPicker(NumberPicker picker) {
        picker.setMinValue(0);
        picker.setMaxValue(23);
        picker.setDisplayedValues(twoDigitLabels(0, 23, 1));
        picker.setWrapSelectorWheel(true);
        picker.setDescendantFocusability(NumberPicker.FOCUS_BLOCK_DESCENDANTS);
    }

    private void setupMinutePicker(NumberPicker picker) {
        picker.setMinValue(0);
        picker.setMaxValue(59 / MINUTE_STEP);
        picker.setDisplayedValues(twoDigitLabels(0, 55, MINUTE_STEP));
        picker.setWrapSelectorWheel(true);
        picker.setDescendantFocusability(NumberPicker.FOCUS_BLOCK_DESCENDANTS);
    }

    private void setPickerTime(NumberPicker hourPicker, NumberPicker minutePicker, int minuteOfDay) {
        int clamped = Math.max(0, Math.min(ScheduleRule.MINUTES_PER_DAY - 1, minuteOfDay));
        hourPicker.setValue(clamped / 60);
        int minuteIndex = Math.min(59 / MINUTE_STEP, Math.round((clamped % 60) / (float) MINUTE_STEP));
        minutePicker.setValue(minuteIndex);
    }

    private static String[] twoDigitLabels(int from, int to, int step) {
        int count = (to - from) / step + 1;
        String[] labels = new String[count];
        for (int i = 0; i < count; i++) {
            labels[i] = String.format(Locale.US, "%02d", from + i * step);
        }
        return labels;
    }

    private void styleDayChip(TextView chip, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(17));
        if (selected) {
            bg.setColor(ContextCompat.getColor(requireContext(), R.color.brand_primary));
            chip.setTextColor(ContextCompat.getColor(requireContext(), R.color.brand_on_primary));
        } else {
            bg.setColor(ContextCompat.getColor(requireContext(), R.color.bg_subtle_box));
            bg.setStroke(dp(1), ContextCompat.getColor(requireContext(), R.color.border_subtle));
            chip.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
        }
        chip.setBackground(bg);
    }

    private void submitConfig(ScheduleConfig candidate,
                              @Nullable String successMessage,
                              @Nullable Runnable onCancelled) {
        if (candidate.isScheduleModeEnabled()) {
            for (ScheduleRule rule : candidate.getRules()) {
                if (rule.isEnabled() && !rule.isValid()) {
                    UiFeedback.showError(requireContext(), "存在无效的已开启时段，请检查设置");
                    if (onCancelled != null) {
                        onCancelled.run();
                    }
                    return;
                }
            }
        }

        ScheduleConfig committed = scheduleManager.getCommittedConfig();
        if (committed.equals(candidate)) {
            renderAll();
            return;
        }

        // 首次提交无门槛，直接保存生效
        if (!scheduleManager.hasEverSubmitted()) {
            applyCommit(candidate, successMessage);
            return;
        }

        long now = System.currentTimeMillis();
        boolean isLoosening = ScheduleManager.isLooseningChange(committed, candidate, now);
        if (isLoosening) {
            String headerMessage = ScheduleManager.isWeeklyDurationReduced(committed, candidate)
                    ? "🔢 缩减管控时长需答题"
                    : "🔢 放宽 24 小时内管控需答题";
            MathChallengeDialog.show(
                    requireContext(),
                    "修改时段验证",
                    headerMessage,
                    () -> applyCommit(candidate, successMessage),
                    () -> {
                        if (onCancelled != null) {
                            onCancelled.run();
                        } else {
                            renderAll();
                        }
                    });
        } else {
            applyCommit(candidate, successMessage);
        }
    }

    private void applyCommit(ScheduleConfig config, @Nullable String successMessage) {
        scheduleManager.commitConfig(config);
        FloatService.notifyScheduleChanged();
        renderAll();
        String message = successMessage;
        if (message == null || message.trim().isEmpty()) {
            if (!config.isScheduleModeEnabled()) {
                message = "已切换为全天管控";
            } else if (!config.hasEffectiveSchedule()) {
                message = "已保存（未开启时段，按全天管控）";
            } else {
                message = "指定时段已生效";
            }
        }
        UiFeedback.show(requireContext(), message);
    }

    private void updateLeisureCountdown() {
        leisureCountdownHandler.removeCallbacks(leisureCountdownTick);
        if (tvLeisureCountdown == null || leisureTimeManager == null) {
            return;
        }
        long remainingMillis = leisureTimeManager.getMaxLeisureTimeRemainingMillis();
        long nextRefreshMillis = LEISURE_COUNTDOWN_REFRESH_INTERVAL_MS;
        if (remainingMillis > 0) {
            tvLeisureCountdown.setText(DateUtils.formatRemainingTime(remainingMillis));
            tvLeisureCountdown.setVisibility(View.VISIBLE);
            nextRefreshMillis = Math.min(nextRefreshMillis, remainingMillis);
        } else if (leisureTimeManager.isLeisureTimeArmed()) {
            tvLeisureCountdown.setText("待触发");
            tvLeisureCountdown.setVisibility(View.VISIBLE);
        } else {
            tvLeisureCountdown.setText("");
            tvLeisureCountdown.setVisibility(View.INVISIBLE);
        }
        leisureCountdownHandler.postDelayed(leisureCountdownTick, nextRefreshMillis);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshStatusSummary();
        updateLeisureCountdown();
        statusHandler.removeCallbacks(statusRefreshRunnable);
        statusHandler.postDelayed(statusRefreshRunnable, STATUS_REFRESH_INTERVAL_MS);
    }

    @Override
    public void onPause() {
        statusHandler.removeCallbacks(statusRefreshRunnable);
        leisureCountdownHandler.removeCallbacks(leisureCountdownTick);
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        statusHandler.removeCallbacks(statusRefreshRunnable);
        leisureCountdownHandler.removeCallbacks(leisureCountdownTick);
        toggleMode = null;
        tvStatusSummary = null;
        customInactiveBar = null;
        btnEnableCustomMode = null;
        allDayCard = null;
        tvAllDaySubtitle = null;
        tvAllDayEnabledBadge = null;
        btnEnableAllDayMode = null;
        rulesSection = null;
        tvEmptyRules = null;
        rulesContainer = null;
        btnAddRule = null;
        tvLeisureCountdown = null;
        super.onDestroyView();
    }
}
