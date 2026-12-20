package com.book.mask.challenge.common;

import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import com.book.mask.config.ChallengeType;
import com.book.mask.constant.Const;
import com.book.mask.personalize.AnswerOverviewRecord;
import com.book.mask.personalize.AnswerOverviewStore;
import com.book.mask.personalize.ChallengeRecord;
import com.book.mask.personalize.ChallengeRecordStore;


/**
 * 文本类答题会话：算术题 / 推理题 / 混合题。负责出题、答案校验、答错换题与回调。
 */
final class TextChallengeSession implements ChallengeSession {

    private static final String TAG = "TextChallenge";

    interface Callbacks {
        void onCorrect();

        void onCancel();
    }

    private final Handler handler;
    private final ChallengeQuestionProvider questionProvider;
    private final ChallengeViewController viewController;
    private Callbacks callbacks;
    private ChallengeType currentType = ChallengeType.ARITHMETIC;
    private String currentAnswer = "";
    private String currentQuestion = "";
    private boolean shown;

    /** 当前题目开始作答的时刻（单调时钟）；0 表示未开始。用于最短作答等待与答题记录的耗时统计。 */
    private long questionStartElapsedMs = 0;

    TextChallengeSession(
            Context context,
            View floatingView,
            WindowManager windowManager,
            WindowManager.LayoutParams layoutParams,
            Handler handler,
            ChallengeQuestionProvider questionProvider,
            ChallengeManager.WindowFocusUpdater windowFocusUpdater) {
        this.handler = handler;
        this.questionProvider = questionProvider;
        this.viewController = new ChallengeViewController(
                context,
                floatingView,
                windowManager,
                layoutParams,
                handler,
                windowFocusUpdater,
                new ChallengeViewController.Callbacks() {
                    @Override
                    public void onSubmit(String answer) {
                        handleSubmitAnswer(answer);
                    }

                    @Override
                    public void onCancel() {
                        handleCancel();
                    }
                });
    }

    void setCallbacks(Callbacks callbacks) {
        this.callbacks = callbacks;
    }

    /**
     * 展示指定题型的新题目。
     *
     * @return 是否成功展示
     */
    boolean show(ChallengeType type) {
        ChallengeQuestionProvider.Question question = questionProvider.getQuestion(type);
        currentType = type;
        currentAnswer = question.getAnswer();
        currentQuestion = question.getContent();
        shown = viewController.show(type, question);
        if (shown) {
            startQuestionClock();
        }
        return shown;
    }

    @Override
    public boolean isActive() {
        return shown;
    }

    @Override
    public void cancel() {
        handleCancel();
    }

    @Override
    public void destroy() {
        destroy(true);
    }

    void destroy(boolean updateWindowFlags) {
        shown = false;
        stopQuestionClock();
        viewController.hide(updateWindowFlags);
    }

    void onWindowSuspended() {
        viewController.onWindowSuspended();
    }

    void onWindowResumed() {
        viewController.onWindowResumed();
    }

    void onThemeChanged() {
        viewController.onThemeChanged();
    }

    private void handleCancel() {
        Log.d(TAG, "用户取消关闭");
        if (callbacks != null) {
            callbacks.onCancel();
        }
    }

    private void handleSubmitAnswer(String userAnswer) {
        if (questionStartElapsedMs != 0
                && SystemClock.elapsedRealtime() - questionStartElapsedMs < Const.MIN_ANSWER_DELAY_MS) {
            viewController.showWaitHint();
            return;
        }

        if (TextUtils.isEmpty(userAnswer)) {
            viewController.showEmptyAnswer();
            return;
        }

        if (currentAnswer.equalsIgnoreCase(userAnswer)) {
            Log.d(TAG, "答题正确");
            recordAnswer(userAnswer, true);
            stopQuestionClock();
            viewController.showCorrectAnswer();
            handler.postDelayed(() -> {
                if (!shown) {
                    return;
                }
                viewController.hideKeyboard();
                if (callbacks != null) {
                    callbacks.onCorrect();
                }
            }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
            return;
        }

        Log.d(TAG, "答题错误: " + userAnswer + " (正确答案: " + currentAnswer + ")");
        recordAnswer(userAnswer, false);
        viewController.showWrongAnswer();
        handler.postDelayed(() -> {
            if (!shown) {
                return;
            }
            ChallengeQuestionProvider.Question question =
                    questionProvider.getQuestion(currentType);
            currentAnswer = question.getAnswer();
            currentQuestion = question.getContent();
            viewController.updateQuestion(currentType, question);
            startQuestionClock();
            Log.d(TAG, "生成新题目，保持输入法显示");
        }, Const.TRANSIENT_FEEDBACK_DURATION_MS);
    }

    /**
     * 落地一条答题记录（算术 / 推理 / 混合），供「答题记录」展示；
     * 详情存 {@link ChallengeRecordStore}，概况存 {@link AnswerOverviewStore}，二者都带实际题型供按题型分组。
     */
    private void recordAnswer(String userAnswer, boolean passed) {
        try {
            ChallengeRecord record = new ChallengeRecord();
            long now = System.currentTimeMillis();
            record.timestamp = now;
            record.question = currentQuestion == null ? "" : currentQuestion;
            record.userAnswer = userAnswer == null ? "" : userAnswer;
            record.correctAnswer = currentAnswer == null ? "" : currentAnswer;
            record.passed = passed;
            record.elapsedSeconds = (int) computeElapsedSeconds();
            String recordType = overviewTypeOf(currentType);
            record.type = recordType;
            new ChallengeRecordStore().addRecord(record);
            AnswerOverviewRecord overview = new AnswerOverviewRecord();
            overview.type = recordType;
            overview.timestamp = now;
            overview.elapsedSeconds = record.elapsedSeconds;
            overview.passed = passed;
            new AnswerOverviewStore().addRecord(overview);
            Log.d(TAG, "已保存答题记录, 答对=" + passed + ", 耗时=" + record.elapsedSeconds);
        } catch (Exception e) {
            Log.e(TAG, "保存答题记录失败", e);
        }
    }

    private static String overviewTypeOf(ChallengeType type) {
        if (type == ChallengeType.ARITHMETIC) {
            return AnswerOverviewRecord.TYPE_ARITHMETIC;
        }
        if (type == ChallengeType.MIXED) {
            return AnswerOverviewRecord.TYPE_MIXED;
        }
        return AnswerOverviewRecord.TYPE_REASONING;
    }

    private long computeElapsedSeconds() {
        if (questionStartElapsedMs == 0) {
            return 0;
        }
        return Math.max(0L, (SystemClock.elapsedRealtime() - questionStartElapsedMs) / 1000L);
    }

    /** 记录当前题目的开始作答时刻，供最短作答等待与答题记录耗时使用（悬浮窗不展示计时）。 */
    private void startQuestionClock() {
        questionStartElapsedMs = SystemClock.elapsedRealtime();
    }

    private void stopQuestionClock() {
        questionStartElapsedMs = 0;
    }
}
