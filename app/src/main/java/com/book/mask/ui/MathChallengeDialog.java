package com.book.mask.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.book.mask.R;
import com.book.mask.constant.Const;
import com.book.mask.constant.QuestionConst;
import com.book.mask.util.ArithmeticUtils;

import java.util.function.Supplier;

/**
 * 算术题验证弹窗（复用 {@code R.layout.dialog_math_challenge}）。
 *
 * <p>用于时段配置放宽、备份导入放宽时段、关闭屏蔽/全局屏蔽及删除自定义 APP 等高敏感操作；
 * 不可通过休闲时刻免答题抵扣，并自动绑定宿主生命周期防止重建泄漏或回调崩溃。
 */
public final class MathChallengeDialog {

    private MathChallengeDialog() {
    }

    public static void show(Context context,
                            String title,
                            String headerMessage,
                            Runnable onVerified,
                            @Nullable Runnable onCancelled) {
        show(context, null, title, headerMessage, onVerified, onCancelled);
    }

    public static AlertDialog show(Context context,
                                   @Nullable LifecycleOwner lifecycleOwner,
                                   String title,
                                   @Nullable String headerMessage,
                                   Runnable onVerified,
                                   @Nullable Runnable onCancelled) {
        return show(
                context,
                lifecycleOwner,
                title,
                headerMessage,
                MathChallengeDialog::createHighestDifficultyQuestion,
                MathChallengeDialog::createHighestDifficultyQuestion,
                onVerified,
                onCancelled);
    }

    public static AlertDialog show(Context context,
                                   @Nullable LifecycleOwner lifecycleOwner,
                                   String title,
                                   @Nullable String headerMessage,
                                   Supplier<String> initialQuestionSupplier,
                                   Supplier<String> retryQuestionSupplier,
                                   Runnable onVerified,
                                   @Nullable Runnable onCancelled) {
        View dialogView = LayoutInflater.from(context)
                .inflate(R.layout.dialog_math_challenge, null);

        TextView headerText = dialogView.findViewById(R.id.tv_math_header);
        TextView questionText = dialogView.findViewById(R.id.tv_math_question);
        View answerRow = dialogView.findViewById(R.id.ll_dialog_math_answer_row);
        EditText answerEdit = dialogView.findViewById(R.id.et_math_answer);
        TextView resultText = dialogView.findViewById(R.id.tv_math_result);
        Button submitButton = dialogView.findViewById(R.id.btn_submit_answer);
        Button cancelButton = dialogView.findViewById(R.id.btn_cancel_close);

        if (headerText != null && headerMessage != null) {
            headerText.setText(headerMessage);
        }

        String question = initialQuestionSupplier.get();
        final int[] correctAnswer = {ArithmeticUtils.getMathAnswer(question)};
        questionText.setText(question);
        alignAnswerRowWithQuestion(dialogView, questionText, answerRow, answerEdit, submitButton);

        Handler mainHandler = new Handler(Looper.getMainLooper());
        final boolean[] verified = {false};
        final boolean[] transitioning = {false};
        final boolean[] destroyed = {false};
        final boolean[] deliveringVerified = {false};
        final boolean[] cancelledNotified = {false};

        LifecycleOwner resolvedOwner = lifecycleOwner != null
                ? lifecycleOwner
                : DialogHeaderHelper.findLifecycleOwner(context);
        Lifecycle lifecycle = resolvedOwner != null ? resolvedOwner.getLifecycle() : null;

        Runnable notifyCancelledOnce = () -> {
            boolean hostDestroyed = destroyed[0]
                    || (lifecycle != null && lifecycle.getCurrentState() == Lifecycle.State.DESTROYED);
            if (cancelledNotified[0] || verified[0] || hostDestroyed) {
                return;
            }
            cancelledNotified[0] = true;
            if (onCancelled != null) {
                onCancelled.run();
            }
        };

        AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setView(dialogView);
        AlertDialog dialog = DialogHeaderHelper.createClosable(builder, title);

        LifecycleEventObserver lifecycleObserver = (source, event) -> {
            if (event == Lifecycle.Event.ON_DESTROY) {
                destroyed[0] = true;
                mainHandler.removeCallbacksAndMessages(null);
                if (dialog.isShowing()) {
                    try {
                        dialog.dismiss();
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        };
        if (lifecycle != null) {
            lifecycle.addObserver(lifecycleObserver);
        }

        dialog.setOnCancelListener(ignored -> {
            mainHandler.removeCallbacksAndMessages(null);
            notifyCancelledOnce.run();
        });
        dialog.setOnDismissListener(ignored -> {
            if (lifecycle != null) {
                lifecycle.removeObserver(lifecycleObserver);
            }
            if (!deliveringVerified[0]) {
                mainHandler.removeCallbacksAndMessages(null);
                notifyCancelledOnce.run();
            }
        });

        submitButton.setOnClickListener(v -> {
            if (verified[0] || transitioning[0] || destroyed[0]) {
                return;
            }
            String userAnswer = answerEdit.getText().toString().trim();
            if (userAnswer.isEmpty()) {
                UiFeedback.showTemporaryText(
                        resultText,
                        "⚠️ 请输入答案",
                        ContextCompat.getColor(context, R.color.status_warning));
                return;
            }

            try {
                int answer = Integer.parseInt(userAnswer);
                if (answer == correctAnswer[0]) {
                    verified[0] = true;
                    submitButton.setEnabled(false);
                    cancelButton.setEnabled(false);
                    DialogHeaderHelper.setCloseButtonEnabled(dialog, false);
                    dialog.setCancelable(false);
                    DialogHeaderHelper.setCanceledOnTouchOutside(dialog, false);
                    UiFeedback.showTemporaryText(
                            resultText,
                            "✅ 验证通过！",
                            ContextCompat.getColor(context, R.color.provider_status_success));
                    mainHandler.postDelayed(() -> {
                        if (destroyed[0]) {
                            return;
                        }
                        deliveringVerified[0] = true;
                        if (dialog.isShowing()) {
                            try {
                                dialog.dismiss();
                            } catch (IllegalArgumentException ignored) {
                            }
                        }
                        if (onVerified != null) {
                            onVerified.run();
                        }
                    }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
                } else {
                    transitioning[0] = true;
                    UiFeedback.showTemporaryText(
                            resultText,
                            "❌ 答案错误，切到下一题",
                            ContextCompat.getColor(context, R.color.status_danger));
                    answerEdit.setText("");
                    mainHandler.postDelayed(() -> {
                        transitioning[0] = false;
                        if (destroyed[0] || !dialog.isShowing()) {
                            return;
                        }
                        String newQuestion = retryQuestionSupplier.get();
                        correctAnswer[0] = ArithmeticUtils.getMathAnswer(newQuestion);
                        questionText.setText(newQuestion);
                        alignAnswerRowWithQuestion(
                                dialogView, questionText, answerRow, answerEdit, submitButton);
                        resultText.setVisibility(View.GONE);
                    }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
                }
            } catch (NumberFormatException e) {
                UiFeedback.showTemporaryText(
                        resultText,
                        "⚠️ 请输入有效数字",
                        ContextCompat.getColor(context, R.color.status_warning));
            }
        });

        cancelButton.setOnClickListener(v -> dialog.cancel());
        answerEdit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                submitButton.performClick();
                return true;
            }
            return false;
        });

        dialog.show();
        answerEdit.requestFocus();
        return dialog;
    }

    private static void alignAnswerRowWithQuestion(
            View dialogView,
            TextView questionText,
            View answerRow,
            EditText answerEdit,
            Button submitButton) {
        if (answerRow == null) {
            return;
        }
        float density = dialogView.getResources().getDisplayMetrics().density;
        int padH = Math.round(10 * density);
        float textNeed = Math.max(
                answerEdit.getPaint().measureText("输入答案"),
                answerEdit.getPaint().measureText("8888888888"));
        int inputWidth = Math.max(
                Math.round(100 * density),
                Math.round(textNeed) + padH * 2 + Math.round(8 * density));

        LinearLayout.LayoutParams answerLp =
                (LinearLayout.LayoutParams) answerEdit.getLayoutParams();
        answerLp.width = inputWidth;
        answerLp.weight = 0f;
        answerEdit.setLayoutParams(answerLp);

        ViewTreeObserver observer = questionText.getViewTreeObserver();
        if (!observer.isAlive()) {
            return;
        }
        final ViewTreeObserver.OnPreDrawListener[] listenerRef =
                new ViewTreeObserver.OnPreDrawListener[1];
        listenerRef[0] = () -> {
            ViewTreeObserver currentObserver = questionText.getViewTreeObserver();
            if (currentObserver.isAlive() && listenerRef[0] != null) {
                currentObserver.removeOnPreDrawListener(listenerRef[0]);
            }
            if (dialogView.getWidth() <= 0) {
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
            int stemLeft = Math.max(0, questionText.getTotalPaddingLeft() + Math.round(minLineLeft));
            int contentWidth = Math.max(
                    0,
                    dialogView.getWidth()
                            - dialogView.getPaddingLeft()
                            - dialogView.getPaddingRight());
            int submitWidth = submitButton.getMeasuredWidth();
            if (submitWidth <= 0) {
                int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
                submitButton.measure(unspecified, unspecified);
                submitWidth = submitButton.getMeasuredWidth();
            }
            int rowWidth = inputWidth + answerLp.getMarginEnd() + submitWidth;
            int startMargin = Math.min(stemLeft, Math.max(0, contentWidth - rowWidth));
            LinearLayout.LayoutParams rowLp =
                    (LinearLayout.LayoutParams) answerRow.getLayoutParams();
            if (Math.abs(startMargin - rowLp.getMarginStart()) > 1) {
                rowLp.leftMargin = startMargin;
                rowLp.setMarginStart(startMargin);
                answerRow.setLayoutParams(rowLp);
                return false;
            }
            return true;
        };
        observer.addOnPreDrawListener(listenerRef[0]);
    }

    private static String createHighestDifficultyQuestion() {
        return ArithmeticUtils.customArithmetic(
                QuestionConst.ADD_LEN_CARD,
                QuestionConst.SUB_LEN_CARD,
                QuestionConst.MUL_FIRST_CARD,
                QuestionConst.MUL_SECOND_CARD);
    }
}
