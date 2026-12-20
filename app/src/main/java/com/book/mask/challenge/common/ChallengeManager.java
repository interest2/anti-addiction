package com.book.mask.challenge.common;

import android.content.Context;
import android.os.Handler;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import com.book.mask.config.ChallengeType;
import com.book.mask.config.CustomApp;
import com.book.mask.config.CustomAppManager;
import com.book.mask.floating.FloatService;

/**
 * 编排答题会话：按当前题型展示文本类题目（算术 / 推理 / 混合）并转发结果。
 */
public class ChallengeManager {

    private static final String TAG = "ChallengeManager";

    public interface OnChallengeListener {
        void onAnswerCorrect();

        void onChallengeCancel();

        default void onWechatQuizFreeCloseRequested() {
            onAnswerCorrect();
        }

        default void onAnswerTransitionStarted() {
        }
    }

    public interface WindowFocusUpdater {
        void setChallengeFocusable(boolean focusable);
    }

    private final Handler handler;
    private final FloatService accessibilityService;
    private final ChallengeQuestionProvider questionProvider;
    private final TextChallengeSession textSession;

    private CustomApp currentApp;
    private OnChallengeListener listener;
    private boolean challengeActive;

    public ChallengeManager(
            Context context,
            View floatingView,
            WindowManager windowManager,
            WindowManager.LayoutParams layoutParams,
            Handler handler,
            FloatService accessibilityService,
            WindowFocusUpdater windowFocusUpdater) {
        this.handler = handler;
        this.accessibilityService = accessibilityService;
        this.questionProvider = new ChallengeQuestionProvider(context);
        this.textSession = new TextChallengeSession(
                context,
                floatingView,
                windowManager,
                layoutParams,
                handler,
                questionProvider,
                windowFocusUpdater);
        this.textSession.setCallbacks(new TextChallengeSession.Callbacks() {
            @Override
            public void onCorrect() {
                onAnswerCorrectInternal();
            }

            @Override
            public void onCancel() {
                handleCancelInternal();
            }

            @Override
            public void onAnswerTransitionStarted() {
                if (listener != null) {
                    listener.onAnswerTransitionStarted();
                }
            }
        });
    }

    public void setCurrentApp(CustomApp app) {
        this.currentApp = app;
    }

    public void setOnChallengeListener(OnChallengeListener listener) {
        this.listener = listener;
    }

    public OnChallengeListener getOnChallengeListener() {
        return listener;
    }

    public boolean isChallengeActive() {
        return challengeActive;
    }

    public boolean isTransitioningAnswer() {
        return challengeActive && textSession.isTransitioningAnswer();
    }

    public void setRerollWaitHint(String hintText) {
        textSession.setRerollWaitHint(hintText);
    }

    /** 当前答题界面展示的是否为算术题；推理 / 应用题（含混合题的非算术分支）返回 false。 */
    public boolean isCurrentArithmeticChallenge() {
        return challengeActive && textSession.isCurrentArithmetic();
    }

    public void showChallenge() {
        boolean wasAlreadyActive = challengeActive;
        ChallengeType selectedType = questionProvider.selectType();
        if (!textSession.show(selectedType)) {
            Log.w(TAG, "文本答题界面展示失败");
            return;
        }
        challengeActive = true;
        if (!wasAlreadyActive && accessibilityService != null) {
            accessibilityService.onChallengeStart();
        }
        Log.d(TAG, "显示答题验证界面");
    }

    public void hideChallenge() {
        if (!challengeActive) {
            return;
        }

        challengeActive = false;
        textSession.destroy(true);
        if (accessibilityService != null) {
            accessibilityService.onChallengeEnd();
        }
        Log.d(TAG, "隐藏答题验证界面");
    }

    public void onWindowSuspended() {
        if (challengeActive) {
            textSession.onWindowSuspended();
        }
    }

    public void onWindowResumed() {
        if (challengeActive) {
            textSession.onWindowResumed();
        }
    }

    public void onThemeChanged() {
        textSession.onThemeChanged();
    }

    /** 永久移除悬浮窗时释放答题会话持有的资源。 */
    public void destroy() {
        boolean wasActive = challengeActive;
        challengeActive = false;
        listener = null;
        textSession.destroy(false);
        if (wasActive && accessibilityService != null) {
            accessibilityService.onChallengeEnd();
        }
        Log.d(TAG, "销毁答题验证会话");
    }

    private void handleCancelInternal() {
        Log.d(TAG, "用户取消关闭");
        boolean canCloseWechatWithoutChallenge =
                currentApp != null
                        && CustomAppManager.WECHAT_PACKAGE.equals(currentApp.getPackageName())
                        && !currentApp.isGlobalBlock();
        hideChallenge();

        if (listener == null) {
            return;
        }
        if (canCloseWechatWithoutChallenge) {
            Log.d(TAG, "微信未开启答题解锁，取消答题时走免答题关闭流程");
            listener.onWechatQuizFreeCloseRequested();
        } else {
            listener.onChallengeCancel();
        }
    }

    private void onAnswerCorrectInternal() {
        Log.d(TAG, "答题正确");
        hideChallenge();
        if (listener != null) {
            listener.onAnswerCorrect();
        }
    }
}
