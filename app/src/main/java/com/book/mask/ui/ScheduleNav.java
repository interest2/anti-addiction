package com.book.mask.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.book.mask.R;
import com.book.mask.challenge.common.ChallengeQuestionProvider;
import com.book.mask.floating.FloatService;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.personalize.ScheduleConfig;
import com.book.mask.personalize.ScheduleManager;
import com.book.mask.personalize.ScheduleRule;
import com.book.mask.util.DateUtils;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 「模式」导航页。
 *
 * <p>两个模式始终可见，只有实际采用的模式显示「当前模式」。勾选框表示时段是否被选用，
 * 只有指定时段模式启用后才参与管控。
 * 同时选用的多个时段允许重叠，实际管控范围按并集生效（仅禁止保存起止时间与重复星期完全相同的时段）。
 * 首次启用指定时段免验证；后续减少防沉迷总时长或放宽 24 小时内管控须立即答对 1 道算术题（在用户自定义难度与 APP 预设默认难度的更难者基础上再调高一档）。
 */
public class ScheduleNav extends Fragment {

    private static final long MINUTE_MS = 60_000L;
    private static final long LEISURE_COUNTDOWN_REFRESH_INTERVAL_MS = 1_000L;
    private static final int MINUTE_STEP = 5;
    private static final String[] SHORT_DAY_LABELS = {"一", "二", "三", "四", "五", "六", "日"};

    private final Handler statusHandler = new Handler(Looper.getMainLooper());
    private final Runnable statusRefreshRunnable = this::refreshStatusSummary;
    private final Runnable leisureCountRefresh = this::refreshLeisureRemainingCount;
    private final Handler leisureCountdownHandler = new Handler(Looper.getMainLooper());
    private final Runnable leisureCountdownTick = this::updateLeisureCountdown;
    private boolean leisureCountdownRunning;

    private ScheduleManager scheduleManager;
    private LeisureTimeManager leisureTimeManager;
    private SettingsDialogManager settingsDialogManager;
    private View allDayHeader;
    private View customHeader;
    private RecyclerView rvRules;
    private ScheduleRuleAdapter ruleAdapter;
    private ItemTouchHelper ruleItemTouchHelper;
    private boolean isDraggingRule;
    private View btnAddRule;
    private TextView tvLeisureCountdown;
    private TextView tvLeisureRemainingCount;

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

        allDayHeader = view.findViewById(R.id.mode_all_day);
        customHeader = view.findViewById(R.id.mode_custom);
        rvRules = view.findViewById(R.id.rv_schedule_rules);
        btnAddRule = view.findViewById(R.id.btn_add_schedule_rule);
        tvLeisureCountdown = view.findViewById(R.id.tv_leisure_time_countdown);
        tvLeisureRemainingCount = view.findViewById(R.id.tv_leisure_remaining_count);

        setupRulesRecyclerView();
        bindListeners(view);
        return view;
    }

    private void setupRulesRecyclerView() {
        rvRules.setLayoutManager(new LinearLayoutManager(requireContext()) {
            @Override
            public boolean canScrollVertically() {
                return false;
            }
        });
        if (rvRules.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) rvRules.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        ruleAdapter = new ScheduleRuleAdapter(
                (position, rule) -> {
                    if (!isDraggingRule) {
                        showRuleEditDialog(new ScheduleRule(rule), position);
                    }
                },
                (position, isChecked) -> {
                    if (!isDraggingRule) {
                        handleRuleToggle(position, isChecked);
                    }
                });
        rvRules.setAdapter(ruleAdapter);

        ruleItemTouchHelper = new ItemTouchHelper(new ItemTouchHelper.Callback() {
            private boolean orderChangedDuringDrag = false;

            @Override
            public boolean isItemViewSwipeEnabled() {
                return false;
            }

            @Override
            public int getMovementFlags(@NonNull RecyclerView recyclerView,
                                        @NonNull RecyclerView.ViewHolder viewHolder) {
                if (ruleAdapter == null || ruleAdapter.getItemCount() <= 1) {
                    return makeMovementFlags(0, 0);
                }
                return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
            }

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder,
                                  @NonNull RecyclerView.ViewHolder target) {
                if (ruleAdapter == null) {
                    return false;
                }
                boolean moved = ruleAdapter.moveItem(
                        viewHolder.getBindingAdapterPosition(),
                        target.getBindingAdapterPosition());
                if (moved) {
                    orderChangedDuringDrag = true;
                }
                return moved;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            }

            @Override
            public void onSelectedChanged(@Nullable RecyclerView.ViewHolder viewHolder,
                                          int actionState) {
                super.onSelectedChanged(viewHolder, actionState);
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                    isDraggingRule = true;
                    orderChangedDuringDrag = false;
                    View itemView = viewHolder.itemView;
                    itemView.setPressed(false);
                    itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    View divider = itemView.findViewById(R.id.view_rule_divider);
                    if (divider != null) {
                        divider.setVisibility(View.INVISIBLE);
                    }
                    itemView.setBackgroundColor(
                            ContextCompat.getColor(itemView.getContext(), R.color.bg_subtle_box));
                    itemView.setTranslationZ(dp(6));
                    itemView.animate().alpha(0.95f).setDuration(120).start();
                }
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                View itemView = viewHolder.itemView;
                itemView.animate().cancel();
                itemView.setAlpha(1f);
                itemView.setTranslationZ(0f);
                itemView.setBackgroundColor(
                        ContextCompat.getColor(itemView.getContext(), R.color.bg_card));
                View divider = itemView.findViewById(R.id.view_rule_divider);
                if (divider != null) {
                    divider.setVisibility(View.VISIBLE);
                }
                isDraggingRule = false;
                if (orderChangedDuringDrag && ruleAdapter != null && scheduleManager != null) {
                    orderChangedDuringDrag = false;
                    scheduleManager.updateRulesOrder(ruleAdapter.getRules());
                }
            }
        });
        ruleItemTouchHelper.attachToRecyclerView(rvRules);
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
        TextView allDayTitle = allDayHeader.findViewById(R.id.tv_mode_title);
        allDayTitle.setText("全天管控");
        TextView customTitle = customHeader.findViewById(R.id.tv_mode_title);
        customTitle.setText("指定时段");

        View enableAllDay = allDayHeader.findViewById(R.id.btn_enable_mode);
        enableAllDay.setContentDescription("启用全天管控");
        enableAllDay.setOnClickListener(v -> {
            ScheduleConfig committed = scheduleManager.getCommittedConfig();
            if (!committed.isScheduleModeEnabled()) {
                return;
            }
            submitConfig(
                    new ScheduleConfig(false, committed.getRules()),
                    "已切换为全天管控",
                    this::renderAll);
        });

        customHeader.findViewById(R.id.btn_enable_mode).setOnClickListener(v -> {
            ScheduleConfig committed = scheduleManager.getCommittedConfig();
            if (committed.getRules().isEmpty()) {
                addRule();
            } else if (committed.getEnabledValidRuleCount() > 0) {
                enableCustomMode(committed);
            }
        });
        btnAddRule.setOnClickListener(v -> addRule());
        view.findViewById(R.id.btn_leisure_time).setOnClickListener(v ->
                settingsDialogManager.showLeisureTimeDialog(getViewLifecycleOwner()));
    }

    private void enableCustomMode(ScheduleConfig committed) {
        submitConfig(
                new ScheduleConfig(true, copyRules(committed.getRules())),
                "已启用指定时段",
                this::renderAll);
    }

    private void addRule() {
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
    }

    private void renderAll() {
        if (!isAdded() || getView() == null || allDayHeader == null || customHeader == null) {
            return;
        }
        ScheduleConfig config = scheduleManager.getCommittedConfig();
        boolean customActive = config.hasEffectiveSchedule();
        renderModeHeader(allDayHeader, !customActive);
        renderModeHeader(customHeader, customActive);
        TextView allDaySummary = allDayHeader.findViewById(R.id.tv_mode_summary);
        allDaySummary.setText(customActive ? "每天 24 小时" : "每天 24 小时生效");
        statusHandler.removeCallbacks(statusRefreshRunnable);
        if (customActive) {
            refreshStatusSummary();
        } else {
            renderCustomSetup(config);
        }
        renderRulesSection(config);
        refreshLeisureRemainingCount();
    }

    private void renderModeHeader(View header, boolean current) {
        header.setBackgroundColor(requireContext().getColor(
                current ? R.color.brand_primary_container : R.color.bg_card));
        TextView summary = header.findViewById(R.id.tv_mode_summary);
        summary.setTextColor(requireContext().getColor(
                current ? R.color.brand_on_primary_container : R.color.text_secondary));
        header.findViewById(R.id.tv_current_mode).setVisibility(current ? View.VISIBLE : View.GONE);
        header.findViewById(R.id.btn_enable_mode).setVisibility(current ? View.GONE : View.VISIBLE);
    }

    private void renderCustomSetup(ScheduleConfig config) {
        TextView summary = customHeader.findViewById(R.id.tv_mode_summary);
        MaterialButton enable = customHeader.findViewById(R.id.btn_enable_mode);
        int selected = config.getEnabledValidRuleCount();
        if (config.getRules().isEmpty()) {
            summary.setText("仅在所选时段内管控");
            enable.setText("添加并启用");
            enable.setContentDescription("添加并启用指定时段");
        } else if (selected == 0) {
            // 时段全关时实际按全天管控，但保留的模式开关决定了重新勾选时是否自动启用。
            summary.setText(config.isScheduleModeEnabled()
                    ? "勾选时段后自动启用" : "请先勾选要使用的时段");
            enable.setVisibility(View.GONE);
        } else {
            summary.setText("未启用 · 已选 " + selected + " 段");
            enable.setText("启用");
            enable.setContentDescription("启用指定时段");
        }
    }

    private void refreshStatusSummary() {
        long now = System.currentTimeMillis();
        TextView summary = customHeader.findViewById(R.id.tv_mode_summary);
        summary.setText(scheduleManager.formatActiveStatusSummary(now));
        // 与规则的整分边界对齐，避免时段开始或结束后状态滞后。
        if (isResumed()) {
            statusHandler.postDelayed(statusRefreshRunnable, MINUTE_MS - now % MINUTE_MS);
        }
    }

    private void renderRulesSection(ScheduleConfig config) {
        if (isDraggingRule || rvRules == null || ruleAdapter == null) {
            return;
        }
        List<ScheduleRule> rules = config.getRules();
        boolean customActive = config.hasEffectiveSchedule();
        rvRules.setVisibility(rules.isEmpty() ? View.GONE : View.VISIBLE);
        ruleAdapter.updateData(rules, customActive);
        btnAddRule.setVisibility(!rules.isEmpty() && rules.size() < ScheduleManager.MAX_RULES
                ? View.VISIBLE : View.GONE);
    }

    private interface OnRuleClickListener {
        void onRuleClick(int position, ScheduleRule rule);
    }

    private interface OnRuleToggleListener {
        void onRuleToggle(int position, boolean isChecked);
    }

    private static final class ScheduleRuleAdapter
            extends RecyclerView.Adapter<ScheduleRuleAdapter.RuleViewHolder> {

        private final List<ScheduleRule> rules = new ArrayList<>();
        private final OnRuleClickListener clickListener;
        private final OnRuleToggleListener toggleListener;
        private boolean customActive;

        ScheduleRuleAdapter(OnRuleClickListener clickListener,
                            OnRuleToggleListener toggleListener) {
            this.clickListener = clickListener;
            this.toggleListener = toggleListener;
        }

        void updateData(List<ScheduleRule> newRules, boolean customActive) {
            this.rules.clear();
            this.rules.addAll(copyRules(newRules));
            this.customActive = customActive;
            notifyDataSetChanged();
        }

        List<ScheduleRule> getRules() {
            return copyRules(rules);
        }

        boolean moveItem(int fromPosition, int toPosition) {
            if (fromPosition < 0 || fromPosition >= rules.size()
                    || toPosition < 0 || toPosition >= rules.size()
                    || fromPosition == toPosition) {
                return false;
            }
            if (fromPosition < toPosition) {
                for (int i = fromPosition; i < toPosition; i++) {
                    Collections.swap(rules, i, i + 1);
                }
            } else {
                for (int i = fromPosition; i > toPosition; i--) {
                    Collections.swap(rules, i, i - 1);
                }
            }
            notifyItemMoved(fromPosition, toPosition);
            return true;
        }

        @NonNull
        @Override
        public RuleViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View itemView = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_schedule_rule, parent, false);
            return new RuleViewHolder(itemView);
        }

        @Override
        public void onBindViewHolder(@NonNull RuleViewHolder holder, int position) {
            holder.bind(rules.get(position), customActive);
        }

        @Override
        public int getItemCount() {
            return rules.size();
        }

        final class RuleViewHolder extends RecyclerView.ViewHolder {
            private final TextView timeRange;
            private final TextView daysSummary;
            private final MaterialCheckBox checkbox;
            private final View divider;

            RuleViewHolder(@NonNull View itemView) {
                super(itemView);
                timeRange = itemView.findViewById(R.id.tv_rule_time_range);
                daysSummary = itemView.findViewById(R.id.tv_rule_days_summary);
                checkbox = itemView.findViewById(R.id.checkbox_rule);
                divider = itemView.findViewById(R.id.view_rule_divider);

                itemView.setOnClickListener(v -> {
                    int pos = getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pos < rules.size()) {
                        clickListener.onRuleClick(pos, rules.get(pos));
                    }
                });
            }

            void bind(ScheduleRule rule, boolean isCustomActive) {
                int titleColor = ContextCompat.getColor(
                        itemView.getContext(),
                        (isCustomActive && rule.isEnabled())
                                ? R.color.text_title : R.color.text_secondary);
                int secondary = ContextCompat.getColor(
                        itemView.getContext(), R.color.text_secondary);

                timeRange.setText(rule.formatTimeRange());
                timeRange.setTextColor(titleColor);
                daysSummary.setText(rule.formatDaysSummary());

                if (divider != null) {
                    divider.setVisibility(View.VISIBLE);
                }
                itemView.setAlpha(1f);
                itemView.setTranslationZ(0f);
                itemView.setBackgroundColor(
                        ContextCompat.getColor(itemView.getContext(), R.color.bg_card));

                if (isCustomActive) {
                    checkbox.setButtonTintList(null);
                    checkbox.setUseMaterialThemeColors(true);
                } else {
                    checkbox.setUseMaterialThemeColors(false);
                    checkbox.setButtonTintList(ColorStateList.valueOf(secondary));
                }
                checkbox.setContentDescription(
                        "选用" + daysSummary.getText() + " " + timeRange.getText());
                checkbox.setOnCheckedChangeListener(null);
                checkbox.setChecked(rule.isEnabled());
                checkbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    int pos = getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pos < rules.size()) {
                        toggleListener.onRuleToggle(pos, isChecked);
                    }
                });
            }
        }
    }

    private void handleRuleToggle(int index, boolean isChecked) {
        ScheduleConfig committed = scheduleManager.getCommittedConfig();
        List<ScheduleRule> candidateRules = copyRules(committed.getRules());
        if (index < 0 || index >= candidateRules.size()) {
            renderAll();
            return;
        }
        candidateRules.get(index).setEnabled(isChecked);
        boolean targetModeEnabled = committed.isScheduleModeEnabled();
        ScheduleConfig candidateConfig = new ScheduleConfig(targetModeEnabled, candidateRules);
        String message;
        if (targetModeEnabled && !candidateConfig.hasEffectiveSchedule()) {
            message = "未选用时段，已切回全天管控";
        } else if (isChecked && !targetModeEnabled) {
            message = "已勾选，启用指定时段后生效";
        } else if (isChecked && !committed.hasEffectiveSchedule()) {
            message = "已启用指定时段";
        } else {
            message = isChecked ? "已选用时段" : "已取消勾选";
        }
        submitConfig(candidateConfig, message, this::renderAll);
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
        setupEndHourPicker(npEndHour);
        npEndMinute.setDescendantFocusability(NumberPicker.FOCUS_BLOCK_DESCENDANTS);

        setPickerTime(npStartHour, npStartMinute, editingRule.getStartMinuteOfDay());
        int[] endParts = splitEndMinuteOfDay(editingRule.getEndMinuteOfDay());
        final int[] preferredEndMinute = new int[]{endParts[1]};
        npEndHour.setValue(endParts[0]);
        applyEndMinutePickerForHour(npEndMinute, endParts[0], preferredEndMinute[0]);

        final TextView[] dayChips = new TextView[7];
        Runnable syncLabels = () -> {
            int startMin = npStartHour.getValue() * 60 + npStartMinute.getValue() * MINUTE_STEP;
            int endMin = computeEndMinuteOfDay(npEndHour.getValue(), npEndMinute.getValue());
            editingRule.setStartMinuteOfDay(startMin);
            editingRule.setEndMinuteOfDay(endMin);

            tvEndLabel.setText(editingRule.isCrossMidnight() ? "结束（次日）" : "结束");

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
        npEndHour.setOnValueChangedListener((picker, oldVal, newVal) -> {
            applyEndMinutePickerForHour(npEndMinute, newVal, preferredEndMinute[0]);
            tvError.setVisibility(View.GONE);
            syncLabels.run();
        });
        npEndMinute.setOnValueChangedListener((picker, oldVal, newVal) -> {
            preferredEndMinute[0] = endMinuteIndexToValue(npEndHour.getValue(), newVal);
            tvError.setVisibility(View.GONE);
            syncLabels.run();
        });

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
                .setView(dialogView);

        AlertDialog dialog = DialogHeaderHelper.createClosable(
                builder, replaceIndex >= 0 ? "编辑时段" : "添加时段");

        MaterialButton btnDelete = dialogView.findViewById(R.id.btn_rule_edit_delete);
        MaterialButton btnCancel = dialogView.findViewById(R.id.btn_rule_edit_cancel);
        MaterialButton btnConfirm = dialogView.findViewById(R.id.btn_rule_edit_confirm);

        if (replaceIndex >= 0) {
            btnDelete.setVisibility(View.VISIBLE);
            btnDelete.setOnClickListener(v -> {
                dialog.dismiss();
                deleteRuleAt(replaceIndex);
            });
        } else {
            btnDelete.setVisibility(View.GONE);
        }
        btnCancel.setOnClickListener(v -> dialog.cancel());
        btnConfirm.setOnClickListener(v -> {
            syncLabels.run();
            ScheduleConfig committed = scheduleManager.getCommittedConfig();
            List<ScheduleRule> currentRules = copyRules(committed.getRules());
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
            if (hasExactDuplicateRule(currentRules, editingRule, replaceIndex)) {
                tvError.setText("已存在完全相同的时段");
                tvError.setVisibility(View.VISIBLE);
                return;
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
            String actionLabel = replaceIndex >= 0 ? "已更新时段" : "已添加时段";
            if (committed.isScheduleModeEnabled()) {
                targetModeEnabled = true;
                message = actionLabel;
            } else if (wasEmpty) {
                targetModeEnabled = true;
                message = "已启用指定时段";
                cancelCallback = () -> {
                    scheduleManager.commitConfig(new ScheduleConfig(false, candidateRules));
                    renderAll();
                };
            } else {
                targetModeEnabled = false;
                message = actionLabel + "（启用指定时段后生效）";
            }

            dialog.dismiss();
            submitConfig(
                    new ScheduleConfig(targetModeEnabled, candidateRules),
                    message,
                    cancelCallback);
        });
        dialog.show();
    }

    private static boolean hasExactDuplicateRule(List<ScheduleRule> rules,
                                                 ScheduleRule candidate,
                                                 int ignoreIndex) {
        for (int i = 0; i < rules.size(); i++) {
            if (i == ignoreIndex) {
                continue;
            }
            ScheduleRule existing = rules.get(i);
            if (existing.getStartMinuteOfDay() == candidate.getStartMinuteOfDay()
                    && existing.getEndMinuteOfDay() == candidate.getEndMinuteOfDay()
                    && existing.getDaysOfWeekMask() == candidate.getDaysOfWeekMask()) {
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

    private void setupEndHourPicker(NumberPicker picker) {
        picker.setMinValue(0);
        picker.setMaxValue(24);
        picker.setDisplayedValues(twoDigitLabels(0, 24, 1));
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

    private void applyEndMinutePickerForHour(NumberPicker picker, int endHour, int preferredMinute) {
        String[] labels = endMinuteLabelsForHour(endHour);
        int targetIndex = endMinuteValueToIndex(endHour, preferredMinute);
        int newMax = labels.length - 1;
        String[] currentLabels = picker.getDisplayedValues();
        if (currentLabels == null || currentLabels.length != labels.length) {
            picker.setDisplayedValues(null);
            if (picker.getValue() > newMax) {
                picker.setValue(targetIndex);
            }
            picker.setMinValue(0);
            picker.setMaxValue(newMax);
            picker.setDisplayedValues(labels);
            picker.setWrapSelectorWheel(labels.length > 1);
        }
        if (picker.getValue() != targetIndex) {
            picker.setValue(targetIndex);
        }
    }

    static String[] endMinuteLabelsForHour(int endHour) {
        if (endHour >= 24) {
            return twoDigitLabels(0, 0, MINUTE_STEP);
        }
        if (endHour <= 0) {
            return twoDigitLabels(MINUTE_STEP, 55, MINUTE_STEP);
        }
        return twoDigitLabels(0, 55, MINUTE_STEP);
    }

    static int clampEndMinuteForHour(int endHour, int preferredMinute) {
        int snapped = Math.max(0, Math.min(55,
                Math.round(preferredMinute / (float) MINUTE_STEP) * MINUTE_STEP));
        if (endHour >= 24) {
            return 0;
        }
        if (endHour <= 0) {
            return Math.max(MINUTE_STEP, snapped);
        }
        return snapped;
    }

    static int endMinuteValueToIndex(int endHour, int preferredMinute) {
        int clamped = clampEndMinuteForHour(endHour, preferredMinute);
        if (endHour >= 24) {
            return 0;
        }
        if (endHour <= 0) {
            return (clamped / MINUTE_STEP) - 1;
        }
        return clamped / MINUTE_STEP;
    }

    static int endMinuteIndexToValue(int endHour, int pickerIndex) {
        if (endHour >= 24) {
            return 0;
        }
        if (endHour <= 0) {
            return Math.max(MINUTE_STEP, Math.min(55, (pickerIndex + 1) * MINUTE_STEP));
        }
        return Math.max(0, Math.min(55, pickerIndex * MINUTE_STEP));
    }

    static int computeEndMinuteOfDay(int endHour, int pickerIndex) {
        if (endHour >= 24) {
            return ScheduleRule.MINUTES_PER_DAY;
        }
        int safeHour = Math.max(0, Math.min(23, endHour));
        return safeHour * 60 + endMinuteIndexToValue(safeHour, pickerIndex);
    }

    static int[] splitEndMinuteOfDay(int endMinuteOfDay) {
        if (endMinuteOfDay == 0 || endMinuteOfDay >= ScheduleRule.MINUTES_PER_DAY) {
            return new int[]{24, 0};
        }
        int snappedTotal = Math.max(MINUTE_STEP, Math.min(
                ScheduleRule.MINUTES_PER_DAY,
                Math.round(endMinuteOfDay / (float) MINUTE_STEP) * MINUTE_STEP));
        if (snappedTotal >= ScheduleRule.MINUTES_PER_DAY) {
            return new int[]{24, 0};
        }
        return new int[]{snappedTotal / 60, snappedTotal % 60};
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
            Context appContext = requireContext().getApplicationContext();
            Supplier<String> questionSupplier =
                    () -> ChallengeQuestionProvider.generateScheduleArithmeticQuestionText(appContext);
            MathChallengeDialog.show(
                    requireContext(),
                    getViewLifecycleOwner(),
                    "修改时段验证",
                    "🔢 缩减管控时长需答题",
                    questionSupplier,
                    questionSupplier,
                    () -> applyCommit(candidate, successMessage),
                    () -> {
                        if (!isAdded() || getView() == null) {
                            return;
                        }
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
        if (!isAdded() || getView() == null) {
            return;
        }
        renderAll();
        String message = successMessage;
        if (message == null || message.trim().isEmpty()) {
            if (!config.isScheduleModeEnabled()) {
                message = "已切换为全天管控";
            } else if (!config.hasEffectiveSchedule()) {
                message = "已保存（未开启时段，按全天管控）";
            } else {
                message = "已启用指定时段";
            }
        }
        UiFeedback.show(requireContext(), message);
    }

    private void refreshLeisureRemainingCount() {
        long now = System.currentTimeMillis();
        int relaxedRemaining = leisureTimeManager.getLeisureRemainingCountToday(
                LeisureTimeManager.LeisureMode.RELAXED);
        tvLeisureRemainingCount.setText(getString(R.string.leisure_remaining_count, relaxedRemaining));

        statusHandler.removeCallbacks(leisureCountRefresh);
        if (isResumed()) {
            statusHandler.postDelayed(leisureCountRefresh, DateUtils.getNextQuotaChangeMillis(now) - now);
        }
    }

    private void updateLeisureCountdown() {
        long remainingMillis = leisureTimeManager.getMaxLeisureTimeRemainingMillis();
        // 分屏时页面可能一直在前台，首次触发免答题才会扣次。
        if (remainingMillis > 0 && !leisureCountdownRunning) {
            refreshLeisureRemainingCount();
        }
        renderLeisureCountdown(remainingMillis);
    }

    private void renderLeisureCountdown(long remainingMillis) {
        leisureCountdownHandler.removeCallbacks(leisureCountdownTick);
        leisureCountdownRunning = remainingMillis > 0;
        long nextRefreshMillis = LEISURE_COUNTDOWN_REFRESH_INTERVAL_MS;
        if (leisureCountdownRunning) {
            String countdownText = DateUtils.formatRemainingTime(remainingMillis);
            if (leisureTimeManager.isRelaxedWindowAccumulatedActive()) {
                String endText = DateUtils.formatHourMinute(
                        leisureTimeManager.getRelaxedActiveWindowEndMillis());
                if (!endText.isEmpty()) {
                    countdownText = "剩余 " + countdownText + "\n" + endText + " 到期";
                }
            }
            if (!countdownText.contentEquals(tvLeisureCountdown.getText())) {
                tvLeisureCountdown.setText(countdownText);
            }
            if (tvLeisureCountdown.getVisibility() != View.VISIBLE) {
                tvLeisureCountdown.setVisibility(View.VISIBLE);
            }
            long nextTickMillis = leisureTimeManager.getNextCountdownRefreshDelayMillis(
                    LEISURE_COUNTDOWN_REFRESH_INTERVAL_MS);
            nextRefreshMillis = nextTickMillis > 0L
                    ? nextTickMillis
                    : LEISURE_COUNTDOWN_REFRESH_INTERVAL_MS;
        } else if (leisureTimeManager.isLeisureTimeArmed()) {
            String armedText = "待触发";
            if (!armedText.contentEquals(tvLeisureCountdown.getText())) {
                tvLeisureCountdown.setText(armedText);
            }
            if (tvLeisureCountdown.getVisibility() != View.VISIBLE) {
                tvLeisureCountdown.setVisibility(View.VISIBLE);
            }
        } else {
            if (tvLeisureCountdown.getText().length() > 0) {
                tvLeisureCountdown.setText("");
            }
            if (tvLeisureCountdown.getVisibility() != View.INVISIBLE) {
                tvLeisureCountdown.setVisibility(View.INVISIBLE);
            }
        }
        if (isResumed()) {
            leisureCountdownHandler.postDelayed(leisureCountdownTick, nextRefreshMillis);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onResume() {
        super.onResume();
        renderAll();
        renderLeisureCountdown(leisureTimeManager.getMaxLeisureTimeRemainingMillis());
    }

    @Override
    public void onPause() {
        statusHandler.removeCallbacks(statusRefreshRunnable);
        statusHandler.removeCallbacks(leisureCountRefresh);
        leisureCountdownHandler.removeCallbacks(leisureCountdownTick);
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        statusHandler.removeCallbacks(statusRefreshRunnable);
        statusHandler.removeCallbacks(leisureCountRefresh);
        leisureCountdownHandler.removeCallbacks(leisureCountdownTick);
        if (ruleItemTouchHelper != null) {
            ruleItemTouchHelper.attachToRecyclerView(null);
            ruleItemTouchHelper = null;
        }
        ruleAdapter = null;
        rvRules = null;
        isDraggingRule = false;
        allDayHeader = null;
        customHeader = null;
        btnAddRule = null;
        tvLeisureCountdown = null;
        tvLeisureRemainingCount = null;
        super.onDestroyView();
    }
}
