package com.book.mask.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.book.mask.R;
import com.book.mask.constant.Const;
import com.book.mask.constant.QuestionConst;
import com.book.mask.util.ArithmeticUtils;

/**
 * 最高难度算术题验证弹窗（复用 {@code R.layout.dialog_math_challenge}）。
 *
 * <p>用于时段配置放宽或备份导入放宽时段等高敏感操作；答错后切换下一道同难度题，
 * 不可通过休闲时刻免答题抵扣。
 */
public final class MathChallengeDialog {

    private MathChallengeDialog() {
    }

    public static void show(Context context,
                            String title,
                            String headerMessage,
                            Runnable onVerified,
                            @Nullable Runnable onCancelled) {
        View dialogView = LayoutInflater.from(context)
                .inflate(R.layout.dialog_math_challenge, null);

        TextView headerText = dialogView.findViewById(R.id.tv_math_header);
        TextView questionText = dialogView.findViewById(R.id.tv_math_question);
        EditText answerEdit = dialogView.findViewById(R.id.et_math_answer);
        TextView resultText = dialogView.findViewById(R.id.tv_math_result);
        Button submitButton = dialogView.findViewById(R.id.btn_submit_answer);
        Button cancelButton = dialogView.findViewById(R.id.btn_cancel_close);

        if (headerText != null && headerMessage != null) {
            headerText.setText(headerMessage);
        }

        String question = createHighestDifficultyQuestion();
        final int[] correctAnswer = {ArithmeticUtils.getMathAnswer(question)};
        questionText.setText(question);

        Handler mainHandler = new Handler(Looper.getMainLooper());
        final boolean[] verified = {false};

        android.app.AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setView(dialogView);
        AlertDialog dialog = DialogHeaderHelper.createClosable(builder, title);
        dialog.setOnCancelListener(ignored -> {
            mainHandler.removeCallbacksAndMessages(null);
            if (!verified[0] && onCancelled != null) {
                onCancelled.run();
            }
        });

        submitButton.setOnClickListener(v -> {
            String userAnswer = answerEdit.getText().toString().trim();
            if (userAnswer.isEmpty()) {
                UiFeedback.showTemporaryText(resultText, "⚠️ 请输入答案", 0xFFFF5722);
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
                    dialog.setCanceledOnTouchOutside(false);
                    UiFeedback.showTemporaryText(
                            resultText,
                            "✅ 验证通过！",
                            context.getColor(android.R.color.holo_green_light));
                    mainHandler.postDelayed(() -> {
                        if (dialog.isShowing()) {
                            dialog.dismiss();
                        }
                        if (onVerified != null) {
                            onVerified.run();
                        }
                    }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
                } else {
                    UiFeedback.showTemporaryText(
                            resultText,
                            "❌ 答案错误，切到下一题",
                            context.getColor(android.R.color.holo_red_light));
                    answerEdit.setText("");
                    mainHandler.postDelayed(() -> {
                        if (!dialog.isShowing()) {
                            return;
                        }
                        String newQuestion = createHighestDifficultyQuestion();
                        correctAnswer[0] = ArithmeticUtils.getMathAnswer(newQuestion);
                        questionText.setText(newQuestion);
                        resultText.setVisibility(View.GONE);
                    }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
                }
            } catch (NumberFormatException e) {
                UiFeedback.showTemporaryText(resultText, "⚠️ 请输入有效数字", 0xFFFF5722);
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
    }

    private static String createHighestDifficultyQuestion() {
        return ArithmeticUtils.customArithmetic(
                QuestionConst.ADD_LEN_CARD,
                QuestionConst.SUB_LEN_CARD,
                QuestionConst.MUL_FIRST_CARD,
                QuestionConst.MUL_SECOND_CARD);
    }
}
