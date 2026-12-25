package com.book.mask.challenge.common;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.util.Log;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.book.mask.R;
import com.book.mask.config.ChallengeType;
import com.book.mask.constant.Const;
import com.book.mask.ui.AppThemeManager;

import java.util.Locale;

/**
 * 负责答题悬浮层的组件绑定、渲染、输入法与焦点管理。
 */
final class ChallengeViewController {

    private static final String TAG = "ChallengeView";
    private static final long KEYBOARD_DELAY_MILLIS = 300L;
    private static final long FOCUS_CHECK_INTERVAL_MILLIS = 1000L;
    private static final int KEYBOARD_VISIBILITY_THRESHOLD_DP = 100;
    private static final int KEYBOARD_CHALLENGE_GAP_DP = 6;
    private static final int MIN_QUESTION_HEIGHT_DP = 72;
    private static final int CHALLENGE_TOP_MARGIN_DP = 14;
    private static final int CHALLENGE_HORIZONTAL_MARGIN_DP = 16;
    private static final int CHALLENGE_LONG_HORIZONTAL_MARGIN_DP = 12;
    private static final int CARD_HORIZONTAL_PADDING_DP = 16;
    private static final int CARD_LONG_HORIZONTAL_PADDING_DP = 10;
    private static final int CARD_TOP_PADDING_DP = 12;
    private static final int CARD_LONG_TOP_PADDING_DP = 10;
    private static final int CARD_BOTTOM_PADDING_DP = 8;
    private static final int QUESTION_SCROLL_BOTTOM_MARGIN_DP = 10;
    private static final int QUESTION_LONG_SCROLL_BOTTOM_MARGIN_DP = 8;
    private static final float ARITHMETIC_LINE_SPACING_MULTIPLIER = 1.45f;
    private static final float LONG_QUESTION_LINE_SPACING_MULTIPLIER = 1.20f;

    interface Callbacks {
        void onSubmit(String answer);

        void onCancel();
    }

    private final Context context;
    private final View floatingView;
    private final WindowManager windowManager;
    private final WindowManager.LayoutParams windowLayoutParams;
    private final Handler handler;
    private final ChallengeManager.WindowFocusUpdater windowFocusUpdater;
    private final Callbacks callbacks;

    private View challengeLayout;
    private View challengeCard;
    private TextView challengeTitle;
    private TextView rerollHintText;
    private TextView questionText;
    private View answerRow;
    private EditText answerEdit;
    private Button submitButton;
    private Button cancelButton;
    private TextView resultText;
    private ScrollView questionScrollView;
    private View closeButton;
    private View topInfoLayout;

    private boolean initialized;
    private boolean shown;
    private boolean selectingText;
    private boolean keyboardLayoutListenerRegistered;
    private boolean topInfoVisibilityCaptured;
    private int topInfoVisibilityBeforeChallenge;
    private ChallengeType currentRenderedType = ChallengeType.ARITHMETIC;
    private ViewTreeObserver.OnPreDrawListener answerAlignmentPreDrawListener;

    private final Runnable focusKeeper = this::keepAnswerInputFocused;
    private final Runnable showKeyboardRunnable = this::showKeyboardAndStartFocusKeeper;
    private final Runnable keyboardPositionUpdater = this::updateQuestionHeightForKeyboard;
    private final Runnable resultHider = this::hideResult;
    private final ViewTreeObserver.OnGlobalLayoutListener keyboardLayoutListener =
            this::updateQuestionHeightForKeyboard;

    ChallengeViewController(
            Context context,
            View floatingView,
            WindowManager windowManager,
            WindowManager.LayoutParams windowLayoutParams,
            Handler handler,
            ChallengeManager.WindowFocusUpdater windowFocusUpdater,
            Callbacks callbacks) {
        this.context = context;
        this.floatingView = floatingView;
        this.windowManager = windowManager;
        this.windowLayoutParams = windowLayoutParams;
        this.handler = handler;
        this.windowFocusUpdater = windowFocusUpdater;
        this.callbacks = callbacks;
    }

    boolean show(ChallengeType type, ChallengeQuestionProvider.Question question) {
        if (!ensureInitialized()) {
            return false;
        }

        stopFocusTasks();
        shown = true;
        hideTopInfo();
        setRerollWaitHint(null);
        renderQuestion(type, question);
        answerEdit.setText("");
        hideResult();
        challengeLayout.setTranslationY(0);
        challengeLayout.setVisibility(View.VISIBLE);
        challengeLayout.bringToFront();
        closeButton.bringToFront();

        if (windowFocusUpdater != null) {
            windowFocusUpdater.setChallengeFocusable(true);
        } else {
            windowLayoutParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
            windowLayoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            if (floatingView.isAttachedToWindow()) {
                try {
                    windowManager.updateViewLayout(floatingView, windowLayoutParams);
                } catch (RuntimeException e) {
                    Log.w(TAG, "展示答题层时更新悬浮窗参数失败", e);
                }
            }
        }
        startKeyboardAwarePositioning();

        answerEdit.setFocusable(true);
        answerEdit.setFocusableInTouchMode(true);
        answerEdit.requestFocus();
        handler.postDelayed(showKeyboardRunnable, KEYBOARD_DELAY_MILLIS);
        return true;
    }

    void updateQuestion(ChallengeType type, ChallengeQuestionProvider.Question question) {
        if (!initialized || !shown) {
            return;
        }
        renderQuestion(type, question);
        answerEdit.setText("");
        answerEdit.requestFocus();
        hideResult();
    }

    void showEmptyAnswer() {
        Context themedContext = AppThemeManager.wrapThemedContext(context);
        showResult("⚠️ 请输入答案", ContextCompat.getColor(themedContext, R.color.status_danger));
    }

    /** 题目展示后过早点确定：仅提示等待，不进入校验。 */
    void showWaitHint() {
        Context themedContext = AppThemeManager.wrapThemedContext(context);
        showResult(
                String.format(Locale.US, "请等待%d秒再作答", Const.MIN_ANSWER_DELAY_MS / 1000),
                ContextCompat.getColor(themedContext, R.color.status_warning));
    }

    void showCorrectAnswer() {
        Context themedContext = AppThemeManager.wrapThemedContext(context);
        showResult(
                "✅ 答案正确！",
                ContextCompat.getColor(themedContext, R.color.provider_status_success));
    }

    void showWrongAnswer() {
        Context themedContext = AppThemeManager.wrapThemedContext(context);
        showResult(
                "❌ 答案错误，切到下一题",
                ContextCompat.getColor(themedContext, R.color.status_danger));
        answerEdit.setText("");
    }

    void hideKeyboard() {
        if (!initialized) {
            return;
        }
        InputMethodManager inputMethodManager =
                (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (inputMethodManager != null) {
            inputMethodManager.hideSoftInputFromWindow(answerEdit.getWindowToken(), 0);
        }
    }

    void hide() {
        hide(true);
    }

    void hide(boolean updateWindowFlags) {
        if (!initialized) {
            return;
        }

        shown = false;
        selectingText = false;
        setRerollWaitHint(null);
        stopFocusTasks();
        stopKeyboardAwarePositioning();
        clearAnswerAlignmentPreDrawListener();
        hideKeyboard();
        answerEdit.clearFocus();
        applyQuestionStyle(ChallengeType.ARITHMETIC);
        challengeLayout.setTranslationY(0);
        challengeLayout.setVisibility(View.GONE);
        restoreTopInfo();

        if (!updateWindowFlags) {
            return;
        }
        if (windowFocusUpdater != null) {
            windowFocusUpdater.setChallengeFocusable(false);
        } else {
            windowLayoutParams.flags =
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
            if (floatingView.isAttachedToWindow()) {
                try {
                    windowManager.updateViewLayout(floatingView, windowLayoutParams);
                } catch (RuntimeException e) {
                    Log.w(TAG, "隐藏答题层时更新悬浮窗参数失败", e);
                }
            }
        }
    }

    void onWindowSuspended() {
        if (!initialized || !shown) {
            return;
        }
        stopFocusTasks();
        hideKeyboard();
    }

    void onWindowResumed() {
        if (!initialized || !shown) {
            return;
        }
        stopFocusTasks();
        answerEdit.requestFocus();
        handler.postDelayed(showKeyboardRunnable, KEYBOARD_DELAY_MILLIS);
    }

    private boolean ensureInitialized() {
        if (initialized) {
            return true;
        }
        if (floatingView == null) {
            return false;
        }

        ViewStub challengeStub = floatingView.findViewById(R.id.math_challenge_stub);
        if (challengeStub != null) {
            challengeStub.inflate();
        }

        challengeLayout = floatingView.findViewById(R.id.math_challenge_layout);
        challengeCard = floatingView.findViewById(R.id.challenge_card_container);
        challengeTitle = floatingView.findViewById(R.id.tv_challenge_title);
        rerollHintText = floatingView.findViewById(R.id.tv_challenge_reroll_hint);
        questionText = floatingView.findViewById(R.id.tv_math_question);
        answerRow = floatingView.findViewById(R.id.ll_challenge_answer_row);
        answerEdit = floatingView.findViewById(R.id.et_math_answer);
        resultText = floatingView.findViewById(R.id.tv_math_result);
        questionScrollView = floatingView.findViewById(R.id.sv_math_question);
        closeButton = floatingView.findViewById(R.id.btn_close);
        topInfoLayout = floatingView.findViewById(R.id.top_info_layout);
        submitButton = floatingView.findViewById(R.id.btn_submit_answer);
        cancelButton = floatingView.findViewById(R.id.btn_cancel_close);
        if (challengeLayout == null
                || challengeCard == null
                || questionText == null
                || answerRow == null
                || answerEdit == null
                || resultText == null
                || closeButton == null
                || topInfoLayout == null
                || submitButton == null
                || cancelButton == null) {
            Log.e(TAG, "答题布局懒加载失败");
            return false;
        }

        // 清除 Material 默认按钮着色，确保自定义圆角主按钮与轻量文字取消按钮生效
        submitButton.setBackgroundTintList(null);
        cancelButton.setBackgroundTintList(null);

        configureQuestionSelection();
        submitButton.setOnClickListener(
                view -> callbacks.onSubmit(answerEdit.getText().toString().trim()));
        cancelButton.setOnClickListener(view -> callbacks.onCancel());
        answerEdit.setOnEditorActionListener((view, actionId, event) -> {
            boolean isEnterKey =
                    event != null
                            && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER;
            if (actionId == EditorInfo.IME_ACTION_DONE || isEnterKey) {
                submitButton.performClick();
                return true;
            }
            return false;
        });
        answerEdit.setOnClickListener(view -> {
            answerEdit.requestFocus();
            showKeyboard(InputMethodManager.SHOW_FORCED);
        });
        answerEdit.setOnFocusChangeListener((view, hasFocus) -> {
            Log.d(TAG, "答案输入框焦点状态变化: " + hasFocus);
            if (hasFocus && shown) {
                showKeyboard(InputMethodManager.SHOW_IMPLICIT);
            }
        });

        initialized = true;
        onThemeChanged();
        return true;
    }

    void onThemeChanged() {
        if (!initialized) {
            return;
        }
        Context themedContext = AppThemeManager.wrapThemedContext(context);
        challengeCard.setBackground(
                ContextCompat.getDrawable(themedContext, R.drawable.floating_window_bg));
        if (challengeTitle != null) {
            challengeTitle.setTextColor(
                    ContextCompat.getColor(themedContext, R.color.text_floating_muted));
        }
        if (rerollHintText != null) {
            rerollHintText.setBackground(
                    ContextCompat.getDrawable(themedContext, R.drawable.bg_floating_delay_pill));
            rerollHintText.setTextColor(
                    ContextCompat.getColor(themedContext, R.color.text_floating_delay_pill));
        }
        questionText.setTextColor(
                ContextCompat.getColor(themedContext, R.color.text_floating_primary));
        answerEdit.setBackground(
                ContextCompat.getDrawable(themedContext, R.drawable.bg_floating_challenge_input));
        answerEdit.setTextColor(
                ContextCompat.getColor(themedContext, R.color.text_floating_input));
        answerEdit.setHintTextColor(
                ContextCompat.getColor(themedContext, R.color.text_tertiary));
        if (submitButton != null) {
            submitButton.setBackgroundTintList(null);
            submitButton.setBackground(
                    ContextCompat.getDrawable(themedContext, R.drawable.bg_floating_submit_btn));
            submitButton.setTextColor(
                    ContextCompat.getColor(themedContext, R.color.brand_on_primary));
        }
        if (cancelButton != null) {
            cancelButton.setBackgroundTintList(null);
            cancelButton.setTextColor(
                    ContextCompat.getColor(themedContext, R.color.text_floating_muted));
        }
    }

    void setRerollWaitHint(String hintText) {
        if (!initialized) {
            return;
        }
        boolean showHint = hintText != null && !hintText.isEmpty();
        if (rerollHintText != null) {
            rerollHintText.setText(showHint ? hintText : "");
            rerollHintText.setVisibility(showHint ? View.VISIBLE : View.GONE);
        }
        if (challengeTitle != null) {
            challengeTitle.setVisibility(showHint ? View.GONE : View.VISIBLE);
        }
    }

    private void hideTopInfo() {
        if (!topInfoVisibilityCaptured) {
            topInfoVisibilityBeforeChallenge = topInfoLayout.getVisibility();
            topInfoVisibilityCaptured = true;
        }
        topInfoLayout.setVisibility(View.GONE);
    }

    private void restoreTopInfo() {
        if (!topInfoVisibilityCaptured) {
            return;
        }
        topInfoLayout.setVisibility(topInfoVisibilityBeforeChallenge);
        topInfoVisibilityCaptured = false;
    }

    private void configureQuestionSelection() {
        questionText.setTextIsSelectable(true);
        questionText.setLongClickable(true);
        questionText.setFocusable(true);
        questionText.setFocusableInTouchMode(true);
        if (questionScrollView != null) {
            questionScrollView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        questionText.setCustomSelectionActionModeCallback(new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                selectingText = true;
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                return false;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                return false;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
                handler.postDelayed(() -> selectingText = false, KEYBOARD_DELAY_MILLIS);
            }
        });
    }

    private void renderQuestion(
            ChallengeType type,
            ChallengeQuestionProvider.Question question) {
        currentRenderedType = type;
        applyQuestionStyle(type);
        questionText.setText(question.getContent());
        updateAnswerRowAlignment(type, question.getContent());
        if (questionScrollView != null) {
            questionScrollView.scrollTo(0, 0);
        }
    }

    private void updateAnswerRowAlignment(ChallengeType type, String questionContent) {
        clearAnswerAlignmentPreDrawListener();
        LinearLayout.LayoutParams answerLp =
                (LinearLayout.LayoutParams) answerEdit.getLayoutParams();
        LinearLayout.LayoutParams rowLp =
                (LinearLayout.LayoutParams) answerRow.getLayoutParams();
        if (type != ChallengeType.ARITHMETIC) {
            answerLp.width = 0;
            answerLp.weight = 1f;
            answerEdit.setPaddingRelative(dpToPx(12), 0, dpToPx(12), 0);
            answerEdit.setLayoutParams(answerLp);
            rowLp.leftMargin = 0;
            rowLp.setMarginStart(0);
            answerRow.setLayoutParams(rowLp);
            return;
        }

        int padH = dpToPx(10);
        answerEdit.setPaddingRelative(padH, 0, padH, 0);
        float textNeed = Math.max(
                answerEdit.getPaint().measureText("输入答案"),
                answerEdit.getPaint().measureText("88888888"));
        int inputWidth = Math.max(dpToPx(96), Math.round(textNeed) + padH * 2 + dpToPx(8));
        answerLp.width = inputWidth;
        answerLp.weight = 0f;
        answerEdit.setLayoutParams(answerLp);

        int cardContentWidth = challengeCard.getWidth() > 0
                ? challengeCard.getWidth() - challengeCard.getPaddingLeft() - challengeCard.getPaddingRight()
                : (floatingView.getWidth() > 0
                        ? floatingView.getWidth()
                        : context.getResources().getDisplayMetrics().widthPixels)
                        - dpToPx(CHALLENGE_HORIZONTAL_MARGIN_DP) * 2
                        - dpToPx(CARD_HORIZONTAL_PADDING_DP) * 2;
        cardContentWidth = Math.max(0, cardContentWidth);

        float maxLineWidth = 0f;
        if (questionContent != null) {
            for (String line : questionContent.split("\n")) {
                maxLineWidth = Math.max(maxLineWidth, questionText.getPaint().measureText(line));
            }
        }
        int measuredStemWidth = Math.min(cardContentWidth, Math.round(maxLineWidth));
        int stemLeft = Math.max(0, Math.round((cardContentWidth - measuredStemWidth) / 2f));

        int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        submitButton.measure(unspecified, unspecified);
        cancelButton.measure(unspecified, unspecified);
        LinearLayout.LayoutParams submitLp =
                (LinearLayout.LayoutParams) submitButton.getLayoutParams();
        LinearLayout.LayoutParams cancelLp =
                (LinearLayout.LayoutParams) cancelButton.getLayoutParams();
        int rowNeededWidth = inputWidth
                + answerLp.getMarginEnd()
                + submitLp.getMarginStart()
                + submitButton.getMeasuredWidth()
                + submitLp.getMarginEnd()
                + cancelLp.getMarginStart()
                + cancelButton.getMeasuredWidth()
                + cancelLp.getMarginEnd();

        int startMargin = Math.min(stemLeft, Math.max(0, cardContentWidth - rowNeededWidth));
        rowLp.leftMargin = startMargin;
        rowLp.setMarginStart(startMargin);
        answerRow.setLayoutParams(rowLp);

        ViewTreeObserver observer = questionText.getViewTreeObserver();
        if (observer.isAlive()) {
            answerAlignmentPreDrawListener = () -> {
                clearAnswerAlignmentPreDrawListener();
                if (!shown
                        || currentRenderedType != ChallengeType.ARITHMETIC
                        || challengeCard.getWidth() <= 0) {
                    return true;
                }
                android.text.Layout layout = questionText.getLayout();
                if (layout == null || layout.getLineCount() == 0) {
                    return true;
                }
                float minLineLeft = Float.MAX_VALUE;
                for (int i = 0; i < layout.getLineCount(); i++) {
                    minLineLeft = Math.min(minLineLeft, layout.getLineLeft(i));
                }
                int scrollOffset = questionScrollView == null
                        ? 0
                        : questionScrollView.getLeft() - challengeCard.getPaddingLeft();
                int actualStemLeft = Math.max(
                        0,
                        scrollOffset
                                + questionText.getLeft()
                                + questionText.getTotalPaddingLeft()
                                + Math.round(minLineLeft));
                int actualCardContentWidth = Math.max(
                        0,
                        challengeCard.getWidth()
                                - challengeCard.getPaddingLeft()
                                - challengeCard.getPaddingRight());
                int actualRowWidth = inputWidth
                        + answerLp.getMarginEnd()
                        + submitLp.getMarginStart()
                        + submitButton.getMeasuredWidth()
                        + submitLp.getMarginEnd()
                        + cancelLp.getMarginStart()
                        + cancelButton.getMeasuredWidth()
                        + cancelLp.getMarginEnd();
                int refinedMargin = Math.min(
                        actualStemLeft, Math.max(0, actualCardContentWidth - actualRowWidth));
                LinearLayout.LayoutParams currentRowLp =
                        (LinearLayout.LayoutParams) answerRow.getLayoutParams();
                if (Math.abs(refinedMargin - currentRowLp.getMarginStart()) > 1) {
                    currentRowLp.leftMargin = refinedMargin;
                    currentRowLp.setMarginStart(refinedMargin);
                    answerRow.setLayoutParams(currentRowLp);
                    return false;
                }
                return true;
            };
            observer.addOnPreDrawListener(answerAlignmentPreDrawListener);
        }
    }

    private void clearAnswerAlignmentPreDrawListener() {
        if (answerAlignmentPreDrawListener == null) {
            return;
        }
        if (questionText != null) {
            ViewTreeObserver observer = questionText.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnPreDrawListener(answerAlignmentPreDrawListener);
            }
        }
        answerAlignmentPreDrawListener = null;
    }

    /** 算术题大字居中；推理 / 混合题题干较长，用小字号并左对齐。 */
    private void applyQuestionStyle(ChallengeType type) {
        RelativeLayout.LayoutParams challengeParams =
                (RelativeLayout.LayoutParams) challengeLayout.getLayoutParams();
        LinearLayout.LayoutParams scrollParams = questionScrollView == null
                ? null
                : (LinearLayout.LayoutParams) questionScrollView.getLayoutParams();

        Context themedContext = AppThemeManager.wrapThemedContext(context);
        challengeCard.setBackground(
                ContextCompat.getDrawable(themedContext, R.drawable.floating_window_bg));
        if (challengeTitle != null) {
            challengeTitle.setTextColor(
                    ContextCompat.getColor(themedContext, R.color.text_floating_muted));
        }
        if (rerollHintText != null) {
            rerollHintText.setBackground(
                    ContextCompat.getDrawable(themedContext, R.drawable.bg_floating_delay_pill));
            rerollHintText.setTextColor(
                    ContextCompat.getColor(themedContext, R.color.text_floating_delay_pill));
        }
        questionText.setTextColor(
                ContextCompat.getColor(themedContext, R.color.text_floating_primary));
        boolean isLongQuestion = type == ChallengeType.MIXED || type == ChallengeType.REASONING;
        questionText.setTypeface(
                isLongQuestion ? Typeface.DEFAULT : Typeface.create("sans-serif-medium", Typeface.NORMAL));
        int fontSize = isLongQuestion ? 16 : 24;
        questionText.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize);
        questionText.setLineSpacing(
                0f,
                isLongQuestion
                        ? LONG_QUESTION_LINE_SPACING_MULTIPLIER
                        : ARITHMETIC_LINE_SPACING_MULTIPLIER);

        int cardHorizontalPadding = dpToPx(
                isLongQuestion ? CARD_LONG_HORIZONTAL_PADDING_DP : CARD_HORIZONTAL_PADDING_DP);
        int cardTopPadding = dpToPx(
                isLongQuestion ? CARD_LONG_TOP_PADDING_DP : CARD_TOP_PADDING_DP);
        int cardBottomPadding = dpToPx(CARD_BOTTOM_PADDING_DP);
        challengeCard.setPaddingRelative(
                cardHorizontalPadding, cardTopPadding, cardHorizontalPadding, cardBottomPadding);

        int horizontalMargin = dpToPx(
                isLongQuestion ? CHALLENGE_LONG_HORIZONTAL_MARGIN_DP : CHALLENGE_HORIZONTAL_MARGIN_DP);
        challengeParams.removeRule(RelativeLayout.BELOW);
        challengeParams.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        challengeParams.topMargin = dpToPx(CHALLENGE_TOP_MARGIN_DP);
        challengeParams.leftMargin = horizontalMargin;
        challengeParams.rightMargin = horizontalMargin;
        challengeParams.setMarginStart(horizontalMargin);
        challengeParams.setMarginEnd(horizontalMargin);
        if (scrollParams != null) {
            scrollParams.height = LinearLayout.LayoutParams.WRAP_CONTENT;
            scrollParams.bottomMargin = dpToPx(
                    isLongQuestion
                            ? QUESTION_LONG_SCROLL_BOTTOM_MARGIN_DP
                            : QUESTION_SCROLL_BOTTOM_MARGIN_DP);
        }

        challengeLayout.setLayoutParams(challengeParams);
        questionText.setGravity(
                type == ChallengeType.ARITHMETIC ? Gravity.CENTER_HORIZONTAL : Gravity.START);
        if (questionScrollView != null) {
            questionScrollView.setLayoutParams(scrollParams);
        }
    }

    private void updateQuestionHeightForKeyboard() {
        if (!shown
                || challengeLayout.getVisibility() != View.VISIBLE
                || challengeLayout.getHeight() == 0
                || floatingView.getHeight() == 0) {
            return;
        }

        Rect visibleFrame = new Rect();
        int[] floatingLocation = new int[2];
        floatingView.getWindowVisibleDisplayFrame(visibleFrame);
        floatingView.getLocationOnScreen(floatingLocation);

        int expectedWindowHeight = windowLayoutParams.height > 0
                ? windowLayoutParams.height
                : floatingView.getHeight();
        int availableBottom = Math.min(
                floatingView.getHeight(),
                Math.max(0, visibleFrame.bottom - floatingLocation[1]));
        boolean keyboardVisible = false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsets insets = floatingView.getRootWindowInsets();
            if (insets != null && insets.isVisible(WindowInsets.Type.ime())) {
                int imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom;
                if (imeBottom > 0) {
                    keyboardVisible = true;
                    availableBottom = Math.min(
                            availableBottom,
                            Math.max(0, expectedWindowHeight - imeBottom));
                }
            }
        }

        int obscuredHeight = expectedWindowHeight - availableBottom;
        if (!keyboardVisible
                && obscuredHeight < dpToPx(KEYBOARD_VISIBILITY_THRESHOLD_DP)) {
            restoreQuestionHeight();
            challengeLayout.setTranslationY(0);
            return;
        }

        constrainQuestionHeight(availableBottom);
        challengeLayout.setTranslationY(0);
    }

    private int constrainQuestionHeight(int availableBottom) {
        if (questionScrollView == null || questionScrollView.getHeight() == 0) {
            return challengeLayout.getHeight();
        }

        int fixedChallengeHeight =
                Math.max(0, challengeLayout.getHeight() - questionScrollView.getHeight());
        int maximumQuestionHeight = Math.max(
                1,
                availableBottom
                        - challengeLayout.getTop()
                        - dpToPx(KEYBOARD_CHALLENGE_GAP_DP)
                        - fixedChallengeHeight);
        int contentHeight = questionText.getMeasuredHeight()
                + questionScrollView.getPaddingTop()
                + questionScrollView.getPaddingBottom();
        int preferredQuestionHeight = contentHeight > 0
                ? contentHeight
                : questionScrollView.getHeight();
        int minimumQuestionHeight = Math.min(
                preferredQuestionHeight,
                dpToPx(MIN_QUESTION_HEIGHT_DP));
        int targetQuestionHeight =
                Math.min(preferredQuestionHeight, maximumQuestionHeight);
        if (maximumQuestionHeight >= minimumQuestionHeight) {
            targetQuestionHeight = Math.max(minimumQuestionHeight, targetQuestionHeight);
        }

        LinearLayout.LayoutParams params =
                (LinearLayout.LayoutParams) questionScrollView.getLayoutParams();
        if (params.height != targetQuestionHeight) {
            params.height = targetQuestionHeight;
            questionScrollView.setLayoutParams(params);
        }
        return fixedChallengeHeight + targetQuestionHeight;
    }

    private void restoreQuestionHeight() {
        if (questionScrollView == null) {
            return;
        }
        LinearLayout.LayoutParams params =
                (LinearLayout.LayoutParams) questionScrollView.getLayoutParams();
        if (params.height != LinearLayout.LayoutParams.WRAP_CONTENT) {
            params.height = LinearLayout.LayoutParams.WRAP_CONTENT;
            questionScrollView.setLayoutParams(params);
        }
    }

    private void startKeyboardAwarePositioning() {
        if (!keyboardLayoutListenerRegistered) {
            ViewTreeObserver observer = floatingView.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.addOnGlobalLayoutListener(keyboardLayoutListener);
                keyboardLayoutListenerRegistered = true;
            }
        }
        floatingView.removeCallbacks(keyboardPositionUpdater);
        floatingView.post(keyboardPositionUpdater);
    }

    private void stopKeyboardAwarePositioning() {
        floatingView.removeCallbacks(keyboardPositionUpdater);
        if (keyboardLayoutListenerRegistered) {
            ViewTreeObserver observer = floatingView.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnGlobalLayoutListener(keyboardLayoutListener);
            }
            keyboardLayoutListenerRegistered = false;
        }
    }

    private void showResult(String message, int color) {
        if (!initialized) {
            return;
        }
        resultText.setText(message);
        resultText.setTextColor(color);
        resultText.setVisibility(View.VISIBLE);
        handler.removeCallbacks(resultHider);
        handler.postDelayed(resultHider, Const.TRANSIENT_FEEDBACK_DURATION_MS);
    }

    private void hideResult() {
        handler.removeCallbacks(resultHider);
        resultText.setText("");
        resultText.setVisibility(View.GONE);
    }

    private void updateTextSelectionState() {
        if (!selectingText) {
            return;
        }
        try {
            int selectionStart = questionText.getSelectionStart();
            int selectionEnd = questionText.getSelectionEnd();
            if (selectionStart < 0 || selectionEnd < 0 || selectionStart == selectionEnd) {
                selectingText = false;
            }
        } catch (RuntimeException exception) {
            selectingText = false;
        }
    }

    private void keepAnswerInputFocused() {
        if (!shown) {
            return;
        }

        updateTextSelectionState();
        if (!selectingText && !answerEdit.hasFocus()) {
            Log.d(TAG, "检测到答案输入框失去焦点，重新获得焦点");
            answerEdit.requestFocus();
            showKeyboard(InputMethodManager.SHOW_IMPLICIT);
        }
        handler.postDelayed(focusKeeper, FOCUS_CHECK_INTERVAL_MILLIS);
    }

    private void showKeyboardAndStartFocusKeeper() {
        if (!shown) {
            return;
        }
        answerEdit.requestFocus();
        showKeyboard(InputMethodManager.SHOW_FORCED);
        handler.postDelayed(focusKeeper, FOCUS_CHECK_INTERVAL_MILLIS);
        Log.d(TAG, "输入法显示完成，开始焦点保持机制");
    }

    private void showKeyboard(int mode) {
        InputMethodManager inputMethodManager =
                (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (inputMethodManager != null) {
            inputMethodManager.showSoftInput(answerEdit, mode);
        }
    }

    private void stopFocusTasks() {
        handler.removeCallbacks(showKeyboardRunnable);
        handler.removeCallbacks(focusKeeper);
    }

    private int dpToPx(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density);
    }
}
