package com.book.mask.ui;

import android.os.Bundle;
import android.text.InputFilter;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.book.mask.R;
import com.book.mask.constant.Const;
import com.book.mask.network.TextFetcher;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.floating.FloatService;
import com.book.mask.reminder.config.ReminderProviderConfig;
import com.book.mask.reminder.config.ReminderProviderConfigStore;
import com.book.mask.util.DateUtils;

public class GoalNav extends Fragment {

    private static final float GOAL_TEXT_SIZE_LARGE_SP = 17f;
    private static final float GOAL_TEXT_SIZE_COMPACT_SP = 16f;
    private static final int GOAL_NORMAL_PADDING_END_DP = 18;
    private static final int GOAL_COMPACT_PADDING_END_DP = 10;

    private RelaxManager relaxManager;
    private AppSettingsManager appSettingsManager;
    private SettingsDialogManager settingsDialogManager;
    private View goalSectionContainer;
    private TextView tvGoalCountdown;
    private TextView tvReminderStyleValue;
    private TextView tvReminderProviderValue;
    private TextView tvGlobalHintSourceValue;
    private TextView tvFloatingStrictReminderValue;
    private TextView tvChallengeTypeValue;
    private TextView tvChallengeShowDelayValue;
    private TextView btnTagSetting, btnTargetDateSetting;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_goal, container, false);
        relaxManager = new RelaxManager(requireContext());
        appSettingsManager = new AppSettingsManager(requireContext());
        settingsDialogManager = new SettingsDialogManager(requireContext(), relaxManager);

        // 初始化控件
        goalSectionContainer = view.findViewById(R.id.goal_section_container);
        goalSectionContainer.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if ((right - left) != (oldRight - oldLeft)) {
                applyGoalTextSizes();
            }
        });
        tvGoalCountdown = view.findViewById(R.id.tv_goal_countdown);
        tvReminderStyleValue = view.findViewById(R.id.tv_reminder_style_value);
        tvReminderProviderValue = view.findViewById(R.id.tv_reminder_provider_value);
        tvGlobalHintSourceValue = view.findViewById(R.id.tv_global_hint_source_value);
        tvFloatingStrictReminderValue = view.findViewById(R.id.tv_floating_strict_reminder_value);
        tvChallengeTypeValue = view.findViewById(R.id.tv_challenge_type_value);
        tvChallengeShowDelayValue = view.findViewById(R.id.tv_challenge_show_delay_value);
        btnTagSetting = view.findViewById(R.id.btn_tag_setting);
        btnTargetDateSetting = view.findViewById(R.id.btn_target_date_setting);

        // 设置按钮点击事件
        btnTagSetting.setOnClickListener(v ->
                settingsDialogManager.showTagSettingDialog(this::onMotivationTagChanged));
        btnTargetDateSetting.setOnClickListener(v ->
                settingsDialogManager.showTargetDateSettingDialog(this::onTargetDateChanged));

        View reminderProviderRow = view.findViewById(R.id.btn_reminder_provider);
        View reminderProviderDivider = view.findViewById(R.id.divider_reminder_provider);
        int reminderProviderVisibility = Const.REMINDER_PROVIDER_SETTINGS_ENABLED
                ? View.VISIBLE
                : View.GONE;
        reminderProviderRow.setVisibility(reminderProviderVisibility);
        reminderProviderDivider.setVisibility(reminderProviderVisibility);
        if (Const.REMINDER_PROVIDER_SETTINGS_ENABLED) {
            reminderProviderRow.setOnClickListener(v -> openReminderProviderSettings());
        }

        // 设置答题类型入口：打开「题目类型」子页面
        View challengeTypeRow = view.findViewById(R.id.btn_challenge_type);
        challengeTypeRow.setOnClickListener(v -> openChallengeTypeSettings());

        View challengeShowDelayRow = view.findViewById(R.id.btn_challenge_show_delay);
        challengeShowDelayRow.setOnClickListener(v ->
                settingsDialogManager.showChallengeShowDelayDialog(this::updateChallengeShowDelayValue));

        View reminderStyleRow = view.findViewById(R.id.btn_reminder_style);
        reminderStyleRow.setOnClickListener(v ->
                settingsDialogManager.showReminderStyleDialog(this::onReminderStyleChanged));

        view.findViewById(R.id.btn_global_hint_source)
                .setOnClickListener(v -> showGlobalHintSourceDialog());

        // 设置悬浮窗额外显示日常提醒按钮
        View floatingStrictReminderRow = view.findViewById(
                R.id.btn_floating_strict_reminder);
        floatingStrictReminderRow.setOnClickListener(v ->
                settingsDialogManager.showFloatingStrictReminderDialog(this::updateReminderValues));

        // 答题记录（可用 Const.ANSWER_RECORDS_ENABLED 控制入口显隐，便于后续恢复）
        View answerRecordsRow = view.findViewById(R.id.btn_answer_records);
        View answerRecordsDivider = view.findViewById(R.id.divider_answer_records);
        int answerRecordsVisibility = Const.ANSWER_RECORDS_ENABLED
                ? View.VISIBLE
                : View.GONE;
        answerRecordsRow.setVisibility(answerRecordsVisibility);
        answerRecordsDivider.setVisibility(answerRecordsVisibility);
        if (Const.ANSWER_RECORDS_ENABLED) {
            answerRecordsRow.setOnClickListener(v -> {
                settingsDialogManager.showAnswerRecordsDialog();
            });
        }

        return view;
    }

    private void openReminderProviderSettings() {
        getParentFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .setCustomAnimations(
                        R.anim.slide_in_right,
                        R.anim.slide_out_left,
                        0,
                        0
                )
                .replace(R.id.fragment_container, new ReminderProviderSettingsNav())
                .addToBackStack(ReminderProviderSettingsNav.class.getSimpleName())
                .commit();
    }

    private void openChallengeTypeSettings() {
        getParentFragmentManager().beginTransaction()
                .setReorderingAllowed(true)
                .setCustomAnimations(
                        R.anim.slide_in_right,
                        R.anim.slide_out_left,
                        0,
                        0
                )
                .replace(R.id.fragment_container, new ChallengeTypeSettingsNav())
                .addToBackStack(ChallengeTypeSettingsNav.class.getSimpleName())
                .commit();
    }

    @Override
    public void onResume() {
        super.onResume();
        updateGoalInfo();
    }

    private void onMotivationTagChanged() {
        updateGoalInfo();
        FloatService.notifyReminderContentChanged();
    }

    private void onTargetDateChanged() {
        updateGoalInfo();
        FloatService.notifyReminderContentChanged();
    }

    private void onReminderStyleChanged() {
        updateReminderValues();
        FloatService.notifyReminderContentChanged();
    }

    private void showGlobalHintSourceDialog() {
        HintSourceDialog.show(
                requireContext(),
                "将作用于所有目标APP的默认警示语",
                appSettingsManager.getGlobalHintSource(),
                appSettingsManager.getGlobalHintCustomText(),
                this::showGlobalHintCustomTextDialog,
                () -> {
                    appSettingsManager.setGlobalHintSource(Const.DEFAULT_HINT_SOURCE, null);
                    onGlobalHintSourceChanged();
                    new TextFetcher(requireContext()).prefetchLatestText();
                    UiFeedback.show(requireContext(), "已选择大模型作为悬浮窗警示语来源");
                });
    }

    private void showGlobalHintCustomTextDialog() {
        float density = getResources().getDisplayMetrics().density;
        int dp24 = Math.round(24 * density);
        int dp8 = Math.round(8 * density);
        int dp4 = Math.round(4 * density);

        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp24, dp4, dp24, dp4);

        TextView messageView = new TextView(requireContext());
        messageView.setText("此警示语将用于所有 APP");
        messageView.setTextSize(14);
        messageView.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
        content.addView(messageView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        EditText input = new EditText(requireContext());
        input.setHint("请输入自定义警示语（不超过100字）");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        String currentText = appSettingsManager.getGlobalHintCustomText();
        input.setText(currentText);
        input.setSelection(input.length());
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        inputParams.topMargin = dp8;
        content.addView(input, inputParams);

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(requireContext())
                .setView(content)
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null);
        android.app.AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "输入自定义警示语");
        dialog.setOnShowListener(ignored ->
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    input.setError(null);
                    String customText = input.getText().toString().trim();
                    if (customText.isEmpty()) {
                        UiFeedback.showInputError(input, "请输入内容");
                        return;
                    }
                    appSettingsManager.setGlobalHintSource(Const.CUSTOM_HINT_SOURCE, customText);
                    onGlobalHintSourceChanged();
                    dialog.dismiss();
                    UiFeedback.show(requireContext(), "自定义警示语设置成功");
                }));
        dialog.show();
    }

    private void onGlobalHintSourceChanged() {
        updateReminderValues();
        FloatService.notifyHintSourceChanged();
    }

    private void updateReminderValues() {
        tvGlobalHintSourceValue.setText(appSettingsManager.getGlobalHintSource());
        String style = appSettingsManager.getReminderStyle();
        tvReminderStyleValue.setText("自定义".equals(style)
                ? appSettingsManager.getReminderCustomStyle()
                : style);

        ReminderProviderConfig provider = new ReminderProviderConfigStore().getActiveConfig();
        tvReminderProviderValue.setText(provider.isOfficial()
                ? "默认"
                : provider.getModel());

        tvFloatingStrictReminderValue.setText(
                formatStrictReminderPreview(appSettingsManager.getFloatingStrictReminder()));
    }

    static String formatStrictReminderPreview(@Nullable String strictReminder) {
        if (strictReminder == null) {
            return Const.DEFAULT_STRICT_REMINDER;
        }
        String firstLine = null;
        String secondLine = null;
        boolean hasMoreLines = false;
        String[] lines = strictReminder.split("\\r\\n|\\n|\\r");
        for (String rawLine : lines) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (firstLine == null) {
                firstLine = trimmed;
            } else if (secondLine == null) {
                secondLine = trimmed;
            } else {
                hasMoreLines = true;
                break;
            }
        }
        if (firstLine == null) {
            return Const.DEFAULT_STRICT_REMINDER;
        }
        if (secondLine == null) {
            return firstLine;
        }
        if (hasMoreLines && !secondLine.endsWith("…") && !secondLine.endsWith("...")) {
            secondLine = secondLine + "…";
        }
        return firstLine + "\n" + secondLine;
    }

    private void bindGoalChip(TextView chip, String value, String placeholder) {
        boolean configured = value != null && !value.isEmpty() && !Const.TARGET_TO_BE_SET.equals(value);
        chip.setBackgroundResource(
                configured ? R.drawable.bg_goal_chip_filled : R.drawable.bg_goal_chip_empty);
        chip.setText(configured ? value : placeholder);
        chip.setTextColor(ContextCompat.getColor(
                requireContext(),
                configured ? R.color.status_danger : R.color.text_secondary));
    }

    private void updateGoalInfo() {
        String date = appSettingsManager.getTargetCompletionDate();
        bindGoalChip(btnTagSetting, appSettingsManager.getMotivationTag(), "设定目标");
        bindGoalChip(btnTargetDateSetting, date, "目标日期");

        // 倒计时
        Integer daysRemaining = DateUtils.getDaysRemaining(date);
        String countdownText = DateUtils.countdownDate(date);
        if (daysRemaining == null || countdownText.isEmpty()) {
            tvGoalCountdown.setText("");
            tvGoalCountdown.setVisibility(View.GONE);
        } else {
            tvGoalCountdown.setText(countdownText);
            tvGoalCountdown.setTextColor(ContextCompat.getColor(
                    requireContext(),
                    R.color.status_danger));
            tvGoalCountdown.setVisibility(View.VISIBLE);
        }

        adjustGoalTextSizes();

        // 答题类型
        tvChallengeTypeValue.setText(settingsDialogManager.getChallengeType().getDisplayName());
        updateChallengeShowDelayValue();
        updateReminderValues();
    }

    private void adjustGoalTextSizes() {
        if (goalSectionContainer == null) {
            return;
        }
        if (goalSectionContainer.getWidth() <= 0) {
            goalSectionContainer.post(this::applyGoalTextSizes);
            return;
        }
        applyGoalTextSizes();
    }

    private void applyGoalTextSizes() {
        if (!isAdded() || goalSectionContainer == null) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        int normalPaddingEndPx = Math.round(GOAL_NORMAL_PADDING_END_DP * density);
        int compactPaddingEndPx = Math.round(GOAL_COMPACT_PADDING_END_DP * density);

        int availableWidth = goalSectionContainer.getWidth()
                - goalSectionContainer.getPaddingStart()
                - normalPaddingEndPx;
        if (availableWidth <= 0) {
            return;
        }

        CharSequence tagText = btnTagSetting.getText();
        CharSequence dateText = btnTargetDateSetting.getText();

        float largeSizePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                GOAL_TEXT_SIZE_LARGE_SP,
                getResources().getDisplayMetrics());

        TextPaint tagPaint = new TextPaint(btnTagSetting.getPaint());
        tagPaint.setTextSize(largeSizePx);
        float tagWidthAtLarge = tagPaint.measureText(tagText, 0, tagText.length())
                + btnTagSetting.getPaddingStart()
                + btnTagSetting.getPaddingEnd();

        TextPaint datePaint = btnTargetDateSetting.getPaint();
        float dateWidth = datePaint.measureText(dateText, 0, dateText.length())
                + btnTargetDateSetting.getPaddingStart()
                + btnTargetDateSetting.getPaddingEnd();

        int gap = 0;
        ViewGroup.LayoutParams tagLp = btnTagSetting.getLayoutParams();
        if (tagLp instanceof ViewGroup.MarginLayoutParams) {
            gap = ((ViewGroup.MarginLayoutParams) tagLp).getMarginEnd();
        }

        boolean willOverflow = Math.ceil(tagWidthAtLarge + gap + dateWidth) > availableWidth;
        float targetSizeSp = willOverflow ? GOAL_TEXT_SIZE_COMPACT_SP : GOAL_TEXT_SIZE_LARGE_SP;
        int targetPaddingEndPx = willOverflow ? compactPaddingEndPx : normalPaddingEndPx;

        applyTextSizeIfChanged(btnTagSetting, targetSizeSp);
        applyTextSizeIfChanged(tvGoalCountdown, targetSizeSp);
        if (goalSectionContainer.getPaddingEnd() != targetPaddingEndPx) {
            goalSectionContainer.setPaddingRelative(
                    goalSectionContainer.getPaddingStart(),
                    goalSectionContainer.getPaddingTop(),
                    targetPaddingEndPx,
                    goalSectionContainer.getPaddingBottom());
        }
    }

    private void applyTextSizeIfChanged(TextView textView, float sizeSp) {
        float targetSizePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                sizeSp,
                getResources().getDisplayMetrics());
        if (Math.abs(textView.getTextSize() - targetSizePx) > 0.5f) {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        }
    }

    private void updateChallengeShowDelayValue() {
        tvChallengeShowDelayValue.setText(settingsDialogManager.getChallengeShowDelaySummaryText());
    }
}
