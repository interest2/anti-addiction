package com.book.mask.floating;

import android.content.Context;
import android.graphics.Typeface;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;
import android.os.Handler;
import android.os.SystemClock;

import androidx.core.content.ContextCompat;

import com.book.mask.R;
import com.book.mask.challenge.common.ChallengeManager;
import com.book.mask.constant.Const;
import com.book.mask.config.CustomApp;
import com.book.mask.config.CustomAppManager;
import com.book.mask.config.InputMethodPackageManager;
import com.book.mask.config.Share;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.personalize.ChallengeSettingsManager;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.personalize.ScheduleManager;
import com.book.mask.network.TextFetcher;
import com.book.mask.ui.AppThemeManager;
import com.book.mask.util.DateUtils;

/**
 * 悬浮窗管理器
 * 负责悬浮窗的显示、隐藏、内容更新等所有相关功能
 */
public class FloatingWindowManager {
    private static final String TAG = "FloatingWindowManager";
    private static final int NON_CHALLENGE_WINDOW_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
    private static final int CHALLENGE_WINDOW_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
    static final int LEISURE_FIRST_CLOSE_DELAY_SECONDS = 5;
    static final int CHALLENGE_REROLL_DELAY_SECONDS = 5;
    
    private Context context;
    private final FloatService accessibilityService;
    private WindowManager windowManager;
    private View floatingView;
    private WindowManager.LayoutParams layoutParams;
    private boolean isFloatingWindowVisible = false;
    private CustomApp currentWindowApp;
    private final WindowSuspensionState windowSuspensionState = new WindowSuspensionState();
    private SuspensionMode suspensionMode = SuspensionMode.NONE;
    private float suspensionOriginalWindowAlpha = 1.0f;
    private int suspensionOriginalWindowFlags = 0;
    private String pageTransitionTargetPackage;
    private Runnable pageTransitionExpiryRunnable;
    private long pageTransitionGeneration = 0;
    private CustomApp systemUiRecoveryApp;
    // 用户改目标后阻塞等待新提醒文字：待刷新期间悬浮窗展示占位文案，预取完成再替换
    private boolean awaitingGoalReminderRefresh = false;
    private int goalReminderPrefetchGeneration = 0;
    private Runnable wechatUnblockCloseRunnable;
    private WechatUnblockCloseState wechatUnblockCloseState = WechatUnblockCloseState.IDLE;
    private Runnable challengeShowDelayRunnable;
    private ChallengeCloseDelayState challengeCloseDelayState = ChallengeCloseDelayState.IDLE;
    private Runnable challengeRerollDelayRunnable;
    private ChallengeRerollDelayState challengeRerollDelayState = ChallengeRerollDelayState.IDLE;
    private Runnable leisureCloseDelayRunnable;
    private LeisureCloseDelayState leisureCloseDelayState = LeisureCloseDelayState.IDLE;

    private enum WechatUnblockCloseState {
        IDLE,
        WAITING,
        READY
    }

    private enum ChallengeCloseDelayState {
        IDLE,
        WAITING,
        READY
    }

    private enum ChallengeRerollDelayState {
        IDLE,
        WAITING,
        READY
    }

    private enum LeisureCloseDelayState {
        IDLE,
        WAITING,
        READY
    }

    private enum SuspensionMode {
        NONE,
        TRANSPARENT_WINDOW,
        INVISIBLE_VIEW
    }
    
    // 管理器依赖
    private ChallengeManager challengeManager;
    private final ChallengeSettingsManager challengeSettingsManager;
    private AppSettingsManager appSettingsManager;
    private LeisureTimeManager leisureTimeManager;
    private RelaxManager relaxManager;
    private ScheduleManager scheduleManager;
    private TextFetcher textFetcher;
    private Handler handler;
    
    // 回调接口
    private OnFloatingWindowListener listener;
    
    public interface OnFloatingWindowListener {
        void onChallengeCorrect();
        void onChallengeCancel();
        /**
         * 请求用休闲时刻免答题关闭悬浮窗。
         *
         * @param slot 宽松版选中的槽位（大档 1 / 大档 2 / 小档）；严格版或免答题已激活时传 null
         */
        boolean onLeisureTimeCloseRequested(LeisureTimeManager.RelaxedSlot slot);
        void onFloatingWindowShownFromHidden();
    }
    
    public FloatingWindowManager(Context context, FloatService accessibilityService,
                                WindowManager windowManager,
                                AppSettingsManager appSettingsManager,
                                LeisureTimeManager leisureTimeManager,
                                RelaxManager relaxManager,
                                TextFetcher textFetcher, Handler handler) {
        this.context = context;
        this.accessibilityService = accessibilityService;
        this.windowManager = windowManager;
        this.appSettingsManager = appSettingsManager;
        this.challengeSettingsManager = new ChallengeSettingsManager(context);
        this.leisureTimeManager = leisureTimeManager;
        this.relaxManager = relaxManager;
        this.scheduleManager = new ScheduleManager(accessibilityService);
        this.textFetcher = textFetcher;
        this.handler = handler;
    }
    
    public void setOnFloatingWindowListener(OnFloatingWindowListener listener) {
        this.listener = listener;
    }
    
    /**
     * 显示悬浮窗
     */
    public void showFloatingWindow(CustomApp currentActiveApp) {
        if (scheduleManager != null && !scheduleManager.isAntiAddictionActiveNow()) {
            Log.d(TAG, "当前处于非防沉迷时段，跳过显示悬浮窗");
            if (isFloatingWindowVisible) {
                hideFloatingWindow();
            }
            return;
        }
        if (currentActiveApp != null
                && ((relaxManager != null
                        && relaxManager.getRecordedRemainingTime(currentActiveApp) > 0)
                        || (leisureTimeManager != null
                                && leisureTimeManager.isAppUnlockedByWindowLeisure(
                                        currentActiveApp.getPackageName())))) {
            Log.d(TAG, "APP " + currentActiveApp.getAppName() + " 仍在解禁有效期内，跳过显示悬浮窗");
            if (isFloatingWindowVisible) {
                hideFloatingWindow();
            }
            return;
        }

        if (tryResumeFromPageTransition(currentActiveApp)) {
            return;
        }

        if (isFloatingWindowVisible) {
            Log.v(TAG, "悬浮窗已显示，跳过重复显示");
            return;
        }
        Log.d(TAG, "开始显示悬浮窗");
        
        // 移除现有悬浮窗（如果存在）
        if (floatingView != null) {
            try {
                windowManager.removeView(floatingView);
            } catch (Exception e) {
                Log.w(TAG, "移除旧悬浮窗时出错", e);
            }
            floatingView = null;
        }
        
        // 创建悬浮窗布局（按当前省电模式与系统深浅色动态包装 Context）
        Context themedContext = AppThemeManager.wrapThemedContext(context);
        LayoutInflater inflater = LayoutInflater.from(themedContext);
        floatingView = inflater.inflate(R.layout.floating_window_layout, null);
        currentWindowApp = currentActiveApp;
        String currentPackageName = currentActiveApp == null ? null : currentActiveApp.getPackageName();
        layoutParams = FloatHelper.getLayoutParams(windowManager, appSettingsManager, currentPackageName);
        
        // 初始化数学题验证管理器
        if (floatingView != null) {
            challengeManager = new ChallengeManager(
                context, floatingView, windowManager, layoutParams, handler, accessibilityService,
                this::setChallengeFocusable
            );

            // 设置当前APP，用于微信APP的特殊处理
            if (currentActiveApp != null) {
                challengeManager.setCurrentApp(currentActiveApp);
            }

            // 更新悬浮窗内容（包括日常提醒）
            updateFloatingWindowContent(currentActiveApp);

            challengeManager.setOnChallengeListener(new ChallengeManager.OnChallengeListener() {
                @Override
                public void onAnswerCorrect() {
                    cancelPendingChallengeReroll();
                    Log.d(TAG, "答题验证成功，关闭悬浮窗");
                    if (listener != null) {
                        listener.onChallengeCorrect();
                    }
                }

                @Override
                public void onChallengeCancel() {
                    cancelPendingChallengeReroll();
                    Log.d(TAG, "用户取消答题验证");
                    if (listener != null) {
                        listener.onChallengeCancel();
                    }
                }

                @Override
                public void onWechatQuizFreeCloseRequested() {
                    handleWechatQuizFreeCloseRequest();
                }

                @Override
                public void onAnswerTransitionStarted() {
                    cancelPendingChallengeReroll();
                }
            });
            
            Button closeButton = floatingView.findViewById(R.id.btn_close);
            closeButton.setOnClickListener(v -> {
                Log.d(TAG, "用户点击关闭按钮");

                boolean wechatChallengeRequired = currentWindowApp != null
                        && CustomAppManager.WECHAT_PACKAGE.equals(
                                currentWindowApp.getPackageName())
                        && currentWindowApp.isGlobalBlock();
                boolean leisureActive = leisureTimeManager != null
                        && leisureTimeManager.isAnyLeisureTimeActive();
                boolean leisureArmed = leisureTimeManager != null
                        && leisureTimeManager.isLeisureTimeArmed();
                if (leisureActive) {
                    cancelPendingLeisureClose();
                    if (listener != null && listener.onLeisureTimeCloseRequested(null)) {
                        Log.d(TAG, "休闲解禁期间免答题关闭悬浮窗");
                        return;
                    }
                } else if (shouldRequireLeisureCloseDelay(leisureArmed, leisureActive)) {
                    if (handleArmedLeisureCloseRequest()) {
                        return;
                    }
                    updateFloatingWindowContent(currentWindowApp);
                } else {
                    cancelPendingLeisureClose();
                }

                if (wechatChallengeRequired) {
                    Log.d(TAG, "微信已开启答题解锁，触发答题验证流程");
                    handleChallengeCloseRequest();
                } else if (currentWindowApp != null
                        && CustomAppManager.WECHAT_PACKAGE.equals(
                                currentWindowApp.getPackageName())) {
                    Log.d(TAG, "微信未开启答题解锁，触发免答题关闭流程");
                    handleWechatQuizFreeCloseRequest();
                } else {
                    handleChallengeCloseRequest();
                }
            });

            // 添加悬浮窗到窗口管理器
            try {
                windowManager.addView(floatingView, layoutParams);
                isFloatingWindowVisible = true;
                clearAllSuspensionState();
                Share.isFloatingWindowVisible = true; // 同步状态
                Log.d(TAG, "悬浮窗显示成功");
                notifyShownFromHidden();
            } catch (Exception e) {
                Log.e(TAG, "显示悬浮窗失败", e);
                isFloatingWindowVisible = false;
                currentWindowApp = null;
                Share.isFloatingWindowVisible = false; // 同步状态
            }

            // 展示已用上次预取的缓存文字渲染；此处静默预取下次文字，不刷新当前窗口
            prefetchReminderText(currentActiveApp);
        }
    }
    
    /**
     * 隐藏悬浮窗
     */
    public void hideFloatingWindow() {
        cancelWechatUnblockClose();
        cancelPendingChallengeShow();
        cancelPendingChallengeReroll();
        cancelPendingLeisureClose();
        systemUiRecoveryApp = null;
        if (isFloatingWindowVisible) {
            Log.d(TAG, "开始隐藏悬浮窗");

            // 永久移除窗口，同时释放答题会话持有的资源。
            if (challengeManager != null) {
                challengeManager.destroy();
            }

            try {
                if (floatingView != null && windowManager != null) {
                    windowManager.removeView(floatingView);
                    floatingView = null;

                    challengeManager = null; // 清理管理器引用

                    Log.d(TAG, "悬浮窗隐藏成功");
                }
            } catch (Exception e) {
                Log.e(TAG, "隐藏悬浮窗失败", e);
            }

            isFloatingWindowVisible = false;
            currentWindowApp = null;
            clearAllSuspensionState();
            Share.isFloatingWindowVisible = false; // 同步状态
        }
    }

    /**
     * 同一 APP 暂时离开目标页面时保留已绘制 Window；超过保留期仍未返回则释放。
     */
    public void suspendForPageTransition(CustomApp targetApp) {
        suspendForTransitionReuse(targetApp, Const.PAGE_TRANSITION_WINDOW_REUSE_MS, "离开目标页面");
    }

    /**
     * 300ms 包名复核场景：离开目标 APP 时保留已绘制 Window（透明且不可触摸），
     * 供复核期及后续短时返回复用；超过保留期仍未返回则释放。
     */
    public void suspendForPackageTransition(CustomApp targetApp) {
        suspendForTransitionReuse(targetApp, Const.PACKAGE_TRANSITION_WINDOW_REUSE_MS, "离开目标 APP");
    }

    private void suspendForTransitionReuse(CustomApp targetApp, long reuseMs, String leaveLabel) {
        if (!isFloatingWindowVisible || floatingView == null || isSuspendedForPageTransition()) {
            return;
        }
        cancelWechatUnblockClose();
        cancelPendingChallengeShow();
        cancelPendingChallengeReroll();
        cancelPendingLeisureClose();

        String targetPackage = targetApp == null ? null : targetApp.getPackageName();
        String currentPackage = currentWindowApp == null ? null : currentWindowApp.getPackageName();
        if (targetPackage == null || !targetPackage.equals(currentPackage)) {
            hideFloatingWindow();
            return;
        }

        if (!suspendAttachedWindow(WindowSuspensionState.Reason.PAGE_TRANSITION)) {
            Log.w(TAG, leaveLabel + "时无法暂停 Window，直接移除后等待按需重建");
            hideFloatingWindow();
            return;
        }

        pageTransitionTargetPackage = targetPackage;
        schedulePageTransitionExpiry(reuseMs);
        Log.d(TAG, leaveLabel + "，悬浮窗已临时隐藏，方式=" + suspensionModeForLog()
                + "，保留 " + reuseMs + "ms");
    }

    private boolean tryResumeFromPageTransition(CustomApp targetApp) {
        if (!isSuspendedForPageTransition() || floatingView == null) {
            return false;
        }
        cancelWechatUnblockClose();
        cancelPendingChallengeShow();
        cancelPendingChallengeReroll();
        cancelPendingLeisureClose();

        String targetPackage = targetApp == null ? null : targetApp.getPackageName();
        if (targetPackage == null) {
            finishPageTransitionHide();
            return false;
        }

        long startedAt = SystemClock.elapsedRealtimeNanos();
        // 暖窗口原本绑定离开时的目标 APP；切到另一个目标 APP 时不再丢弃重建，
        // 而是就地把已绘制的 Window 重新适配到新 APP（几何、内容、答题上下文）后复用。
        boolean switchingTargetApp = !targetPackage.equals(pageTransitionTargetPackage);
        if (switchingTargetApp) {
            if (challengeManager != null && challengeManager.isChallengeActive()) {
                challengeManager.hideChallenge();
            }
            adaptSuspendedWindowToApp(targetApp);
        }
        updateFloatingWindowContent(targetApp);
        if (challengeManager != null) {
            challengeManager.setCurrentApp(targetApp);
        }
        if (!resumeAttachedWindow(WindowSuspensionState.Reason.PAGE_TRANSITION)) {
            Log.e(TAG, "恢复页面切换保留的 Window 失败，重新创建悬浮窗");
            finishPageTransitionHide();
            return false;
        }
        currentWindowApp = targetApp;
        clearPageTransitionMetadata();
        Log.d(TAG, (switchingTargetApp
                        ? "悬浮窗跨目标 APP 复用暖窗口完成，耗时 "
                        : "悬浮窗从页面切换临时隐藏中恢复完成，耗时 ")
                + elapsedMillisSince(startedAt) + "ms");
        prefetchReminderText(targetApp);
        notifyIfWindowActuallyShown();
        return true;
    }

    /**
     * 复用暖窗口切到另一个目标 APP 时，按新 APP 的偏移重算 Window 几何。
     * layoutParams 被 ChallengeViewController 持有引用，只能原地改写、不能替换。
     * 此时 Window 仍处暂停态（透明或 INVISIBLE），更新几何不会造成可见跳动。
     */
    private void adaptSuspendedWindowToApp(CustomApp targetApp) {
        if (layoutParams == null || windowManager == null || floatingView == null) {
            return;
        }

        String packageName = targetApp.getPackageName();
        DisplayMetrics displayMetrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getMetrics(displayMetrics);
        int topOffset = appSettingsManager.getAppFloatingTopOffset(packageName);
        int bottomOffset = appSettingsManager.getAppFloatingBottomOffset(packageName);
        layoutParams.y = topOffset;
        layoutParams.height = Math.max(1, displayMetrics.heightPixels - topOffset - bottomOffset);
        try {
            windowManager.updateViewLayout(floatingView, layoutParams);
        } catch (RuntimeException e) {
            Log.w(TAG, "跨目标 APP 复用时更新悬浮窗几何失败", e);
        }
    }

    private void schedulePageTransitionExpiry(long reuseMs) {
        clearPageTransitionExpiryCallback();
        long generation = ++pageTransitionGeneration;
        pageTransitionExpiryRunnable = () -> {
            if (generation != pageTransitionGeneration || !isSuspendedForPageTransition()) {
                return;
            }
            pageTransitionExpiryRunnable = null;
            Log.d(TAG, "临时保留期结束，移除悬浮窗");
            finishPageTransitionHide();
        };
        handler.postDelayed(pageTransitionExpiryRunnable, reuseMs);
    }

    private void finishPageTransitionHide() {
        if (!isSuspendedForPageTransition()) {
            return;
        }
        hideFloatingWindow();
    }

    private void clearPageTransitionMetadata() {
        clearPageTransitionExpiryCallback();
        pageTransitionTargetPackage = null;
    }

    private void clearPageTransitionExpiryCallback() {
        pageTransitionGeneration++;
        if (pageTransitionExpiryRunnable != null) {
            handler.removeCallbacks(pageTransitionExpiryRunnable);
            pageTransitionExpiryRunnable = null;
        }
    }

    private boolean suspendAttachedWindow(WindowSuspensionState.Reason reason) {
        boolean shouldApplyPhysicalHide = windowSuspensionState.suspend(reason);
        if (!shouldApplyPhysicalHide) {
            return true;
        }

        if (layoutParams != null && windowManager != null && floatingView.getVisibility() == View.VISIBLE) {
            if (challengeManager != null && challengeManager.isChallengeActive()) {
                challengeManager.onWindowSuspended();
            }
            float originalAlpha = layoutParams.alpha;
            int originalFlags = layoutParams.flags;
            layoutParams.alpha = 0.0f;
            layoutParams.flags = originalFlags
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            try {
                windowManager.updateViewLayout(floatingView, layoutParams);
                suspensionOriginalWindowAlpha = originalAlpha;
                suspensionOriginalWindowFlags = originalFlags;
                suspensionMode = SuspensionMode.TRANSPARENT_WINDOW;
                return true;
            } catch (RuntimeException e) {
                layoutParams.alpha = originalAlpha;
                layoutParams.flags = originalFlags;
                Log.w(TAG, "无法使用透明 Window 临时隐藏，回退到 INVISIBLE", e);
            }
        }

        try {
            if (challengeManager != null && challengeManager.isChallengeActive()) {
                challengeManager.onWindowSuspended();
            }
            floatingView.setVisibility(View.INVISIBLE);
            suspensionMode = SuspensionMode.INVISIBLE_VIEW;
            return true;
        } catch (RuntimeException e) {
            windowSuspensionState.resume(reason);
            resetSuspensionRenderingState();
            Log.e(TAG, "悬浮窗临时隐藏失败", e);
            return false;
        }
    }

    private boolean resumeAttachedWindow(WindowSuspensionState.Reason reason) {
        WindowSuspensionState.ResumeAction action = windowSuspensionState.resume(reason);
        if (action == WindowSuspensionState.ResumeAction.NONE
                || action == WindowSuspensionState.ResumeAction.KEEP_HIDDEN) {
            return true;
        }

        try {
            if (suspensionMode == SuspensionMode.TRANSPARENT_WINDOW) {
                layoutParams.alpha = suspensionOriginalWindowAlpha;
                layoutParams.flags = suspensionOriginalWindowFlags;
                windowManager.updateViewLayout(floatingView, layoutParams);
            } else if (suspensionMode == SuspensionMode.INVISIBLE_VIEW) {
                floatingView.setVisibility(View.VISIBLE);
            }
            resetSuspensionRenderingState();
            if (challengeManager != null && challengeManager.isChallengeActive()) {
                challengeManager.onWindowResumed();
            }
            return true;
        } catch (RuntimeException e) {
            resetSuspensionRenderingState();
            Log.e(TAG, "恢复临时隐藏的悬浮窗失败", e);
            return false;
        }
    }

    private void setChallengeFocusable(boolean focusable) {
        if (layoutParams == null || floatingView == null || windowManager == null) {
            return;
        }
        int desiredFlags = focusable ? CHALLENGE_WINDOW_FLAGS : NON_CHALLENGE_WINDOW_FLAGS;
        layoutParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        if (windowSuspensionState.isSuspended()
                && suspensionMode == SuspensionMode.TRANSPARENT_WINDOW) {
            // 暂停期间窗口处于 alpha=0 态，物理窗口必须保持不可触摸且不可获焦；仅更新恢复后的目标 flags
            suspensionOriginalWindowFlags = desiredFlags;
            return;
        }
        layoutParams.flags = desiredFlags;
        if (isFloatingWindowVisible && floatingView.isAttachedToWindow()) {
            try {
                windowManager.updateViewLayout(floatingView, layoutParams);
            } catch (RuntimeException e) {
                Log.w(TAG, "更新悬浮窗焦点标志失败", e);
            }
        }
    }

    private String suspensionModeForLog() {
        return suspensionMode == SuspensionMode.TRANSPARENT_WINDOW
                ? "透明且不可触摸"
                : "INVISIBLE 回退";
    }

    private void notifyIfWindowActuallyShown() {
        if (!windowSuspensionState.isSuspended()) {
            notifyShownFromHidden();
        }
    }

    private void notifyShownFromHidden() {
        if (listener != null) {
            listener.onFloatingWindowShownFromHidden();
        }
    }

    private void clearAllSuspensionState() {
        windowSuspensionState.clear();
        clearPageTransitionMetadata();
        systemUiRecoveryApp = null;
        resetSuspensionRenderingState();
    }

    private void resetSuspensionRenderingState() {
        suspensionMode = SuspensionMode.NONE;
        suspensionOriginalWindowAlpha = 1.0f;
        suspensionOriginalWindowFlags = 0;
    }

    private double elapsedMillisSince(long startedAtNanos) {
        return (SystemClock.elapsedRealtimeNanos() - startedAtNanos) / 1_000_000.0;
    }

    /**
     * SystemUI 持续超过确认时间时临时暂停遮罩，但不从 WindowManager 移除。
     * 回到目标 APP 后直接恢复原 View，避免重新 inflate/addView 产生额外空档。
     */
    public void setSuspendedForSystemUi(boolean suspended) {
        boolean currentlySuspended = windowSuspensionState.hasReason(
                WindowSuspensionState.Reason.SYSTEM_UI
        );
        if (currentlySuspended == suspended) {
            if (!suspended && !isFloatingWindowVisible && systemUiRecoveryApp != null) {
                CustomApp recoveryApp = systemUiRecoveryApp;
                systemUiRecoveryApp = null;
                showFloatingWindow(recoveryApp);
            }
            return;
        }

        if (suspended) {
            if (!isFloatingWindowVisible || floatingView == null) {
                return;
            }
            cancelWechatUnblockClose();
            cancelPendingChallengeShow();
            cancelPendingChallengeReroll();
            cancelPendingLeisureClose();
            systemUiRecoveryApp = null;
            if (!suspendAttachedWindow(WindowSuspensionState.Reason.SYSTEM_UI)) {
                CustomApp recoveryApp = currentWindowApp;
                hideFloatingWindow();
                systemUiRecoveryApp = recoveryApp;
                return;
            }
            Log.d(TAG, "SystemUI 持续存在，临时暂停悬浮窗，方式=" + suspensionModeForLog());
            return;
        }

        CustomApp recoveryApp = currentWindowApp;
        if (Share.currentApp != null
                && ((relaxManager != null
                        && relaxManager.getRecordedRemainingTime(Share.currentApp) > 0)
                        || (leisureTimeManager != null
                                && leisureTimeManager.isAppUnlockedByWindowLeisure(
                                        Share.currentApp.getPackageName())))) {
            Log.d(TAG, "当前 APP " + Share.currentApp.getAppName()
                    + " 仍在解禁有效期内，直接移除悬浮窗而不是从 SystemUI 恢复");
            hideFloatingWindow();
            return;
        }
        if (!resumeAttachedWindow(WindowSuspensionState.Reason.SYSTEM_UI)) {
            hideFloatingWindow();
            if (recoveryApp != null) {
                showFloatingWindow(recoveryApp);
            }
            return;
        }
        Log.d(TAG, "回到目标 APP，恢复悬浮窗");
        notifyIfWindowActuallyShown();
    }
    
    /**
     * 更新悬浮窗内容
     */
    public void updateFloatingWindowContent(CustomApp currentActiveApp) {
        if (floatingView == null) return;

        boolean leisureArmed = leisureTimeManager != null && leisureTimeManager.isLeisureTimeArmed();
        boolean leisureActive = leisureTimeManager != null && leisureTimeManager.isAnyLeisureTimeActive();
        if (!shouldRequireLeisureCloseDelay(leisureArmed, leisureActive)) {
            cancelPendingLeisureClose();
        }

        Context themedContext = AppThemeManager.wrapThemedContext(context);
        refreshGoalCountdown(themedContext);

        TextView contentText = floatingView.findViewById(R.id.tv_content);
        TextView unlockDurationText = floatingView.findViewById(R.id.tv_unlock_duration_hint);
        if (unlockDurationText != null) {
            unlockDurationText.setVisibility(View.GONE);
        }
        if (contentText != null) {
            // 获取缓存的动态文字内容
            String dynamicText = "";

            if (shouldShowLeisureReminder()) {
                // 免答题待触发或进行中时，所有受监测 APP 统一展示对应提示，覆盖大模型与自定义警示语
                dynamicText = leisureTimeManager.isAnyLeisureTimeActive()
                        ? Const.LEISURE_TIME_ACTIVE_REMINDER
                        : Const.LEISURE_TIME_ARMED_REMINDER;
            } else if (currentActiveApp != null) {
                String packageName = currentActiveApp.getPackageName();
                String source = appSettingsManager.getAppHintSource(packageName);

                // 自定义来源
                if (Const.CUSTOM_HINT_SOURCE.equals(source)) {
                    dynamicText = appSettingsManager.getAppHintCustomText(packageName);
                } else {
                    // 大模型来源
                    if (awaitingGoalReminderRefresh) {
                        // 用户刚改目标、新文字尚未就绪，先展示占位文案
                        dynamicText = Const.REMINDER_LOADING_PLACEHOLDER;
                    } else if (textFetcher != null) {
                        dynamicText = textFetcher.getCachedText();
                    }
                }
            }

            if (relaxManager != null) {
                refreshUnlockDurationHint(currentActiveApp);
            }
            String displayText = dynamicText == null ? "" : dynamicText.trim();
            contentText.setText(displayText);
            contentText.setVisibility(displayText.isEmpty() ? View.GONE : View.VISIBLE);
        }

        // 更新日常提醒显示
        updateStrictReminderDisplay();
    }

    private void refreshGoalCountdown(Context themedContext) {
        if (floatingView == null) {
            return;
        }
        TextView goalText = floatingView.findViewById(R.id.tv_goal_countdown);
        if (goalText == null) {
            return;
        }
        goalText.setTextColor(ContextCompat.getColor(themedContext, R.color.text_floating_secondary));
        String targetDateStr = appSettingsManager.getTargetCompletionDate();
        float density = themedContext.getResources().getDisplayMetrics().density;
        // 可用宽度：已布局时取控件实际宽度，否则用屏幕宽度减去左右各 24dp 的内边距；预留 4dp 给加粗数字的额外宽度
        int availableWidth = goalText.getWidth() > 0
                ? goalText.getWidth() - goalText.getPaddingLeft() - goalText.getPaddingRight()
                : themedContext.getResources().getDisplayMetrics().widthPixels - Math.round(48 * density);
        availableWidth -= Math.round(4 * density);
        CharSequence goalHint = DateUtils.buildFloatingGoalHint(
                targetDateStr,
                appSettingsManager.getMotivationTag(),
                ContextCompat.getColor(themedContext, R.color.text_floating_goal_normal),
                ContextCompat.getColor(themedContext, R.color.text_floating_goal_urgent),
                goalText.getPaint(),
                availableWidth);
        goalText.setText(goalHint);
        goalText.setVisibility(goalHint.length() == 0 ? View.GONE : View.VISIBLE);
    }

    /**
     * 仅刷新悬浮窗顶部“下次解禁 X 分钟”提示，不替换当前已展示的大模型警示语。
     * 用于解锁设备或系统时间变化跨过凌晨 03:00 重置时刻后同步展示最新生效时长。
     */
    public void refreshUnlockDurationHint(CustomApp currentActiveApp) {
        if (floatingView == null || relaxManager == null) {
            return;
        }
        TextView unlockDurationText = floatingView.findViewById(R.id.tv_unlock_duration_hint);
        if (unlockDurationText == null) {
            return;
        }
        boolean leisureArmed = leisureTimeManager != null && leisureTimeManager.isLeisureTimeArmed();
        boolean leisureActive = leisureTimeManager != null && leisureTimeManager.isAnyLeisureTimeActive();
        if (!shouldShowUnlockDurationHint(leisureArmed, leisureActive)) {
            unlockDurationText.setVisibility(View.GONE);
            return;
        }
        int intervalSeconds;
        if (currentActiveApp != null) {
            intervalSeconds = relaxManager.getEffectiveAppInterval(currentActiveApp);
        } else {
            intervalSeconds = relaxManager.getDefaultInterval();
        }
        String intervalMinutes = intervalSeconds % 60 == 0
                ? String.valueOf(intervalSeconds / 60)
                : String.valueOf(intervalSeconds / 60.0);
        unlockDurationText.setText("下次解禁 " + intervalMinutes + " 分钟");
        unlockDurationText.setVisibility(View.VISIBLE);
    }
    
    /**
     * 更新日常提醒（座右铭）显示
     */
    private void updateStrictReminderDisplay() {
        if (floatingView == null) return;

        View strictReminderLayout = floatingView.findViewById(R.id.strict_reminder_layout);
        if (strictReminderLayout == null) {
            return;
        }

        boolean leisureArmed = leisureTimeManager != null && leisureTimeManager.isLeisureTimeArmed();
        boolean leisureActive = leisureTimeManager != null && leisureTimeManager.isAnyLeisureTimeActive();
        if (!shouldShowStrictReminder(leisureArmed, leisureActive)) {
            strictReminderLayout.setVisibility(View.GONE);
            return;
        }

        TextView strictReminderText = floatingView.findViewById(R.id.tv_strict_reminder);
        if (strictReminderText != null) {
            String strictReminder = appSettingsManager.getFloatingStrictReminder();
            boolean customStyle = appSettingsManager.hasCustomStrictReminderStyle();
            int fontSize = appSettingsManager.getFloatingStrictReminderFontSize();
            int rawFontColor = appSettingsManager.getFloatingStrictReminderFontColor();
            Context themedContext = AppThemeManager.wrapThemedContext(context);
            int fontColor = AppThemeManager.adaptMottoColorForTheme(themedContext, rawFontColor);

            // 应用字体大小、颜色（深色模式下仅在渲染层适配过暗颜色）与默认/自定义字重
            strictReminderText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, fontSize);
            strictReminderText.setTextColor(fontColor);
            strictReminderText.setTypeface(
                    customStyle
                            ? Typeface.DEFAULT_BOLD
                            : Typeface.create("sans-serif-medium", Typeface.NORMAL));

            // 未自定义文案时展示默认落款
            strictReminderText.setText(
                    strictReminder.isEmpty() ? Const.DEFAULT_STRICT_REMINDER : strictReminder);
            strictReminderLayout.setVisibility(View.VISIBLE);
        }
    }

    private boolean shouldShowLeisureReminder() {
        return leisureTimeManager != null
                && shouldShowLeisureReminder(
                        leisureTimeManager.isLeisureTimeArmed(),
                        leisureTimeManager.isAnyLeisureTimeActive());
    }

    static boolean shouldShowLeisureReminder(boolean leisureArmed, boolean leisureActive) {
        return leisureArmed || leisureActive;
    }

    static boolean shouldShowStrictReminder(boolean leisureArmed, boolean leisureActive) {
        return !shouldShowLeisureReminder(leisureArmed, leisureActive);
    }

    static boolean shouldShowUnlockDurationHint(boolean leisureArmed, boolean leisureActive) {
        return !shouldShowLeisureReminder(leisureArmed, leisureActive);
    }

    static boolean shouldRequireLeisureCloseDelay(boolean leisureArmed, boolean leisureActive) {
        return leisureArmed && !leisureActive;
    }

    /**
     * 悬浮窗展示（首次显示或暖窗口复用）时，预取当前目标与风格对应的提醒文字。
     * 请求完成后仅更新缓存，不替换当前已经展示的文案；新文案在下次创建窗口时读取。
     */
    private void prefetchReminderText(CustomApp app) {
        // 休闲时刻待触发或进行中时展示固定休闲提示，无需为这次悬浮窗继续请求下一条大模型警示语
        if (textFetcher == null || app == null || shouldShowLeisureReminder()) {
            return;
        }
        String packageName = app.getPackageName();
        if (!Const.DEFAULT_HINT_SOURCE.equals(appSettingsManager.getAppHintSource(packageName))) {
            return;
        }
        textFetcher.prefetchLatestText();
    }

    /**
     * 省电模式或系统深浅色切换时，原地刷新已挂载悬浮窗（含暖窗口）配色，
     * 不触发 removeView/addView，也不替换 layoutParams。
     */
    public void onThemeChanged() {
        if (floatingView == null) {
            return;
        }
        Context themedContext = AppThemeManager.wrapThemedContext(context);
        int maskBgColor = ContextCompat.getColor(themedContext, R.color.bg_floating_mask);
        floatingView.setBackgroundColor(maskBgColor);

        TextView delayHint = floatingView.findViewById(R.id.tv_unblock_delay_hint);
        if (delayHint != null) {
            delayHint.setBackground(
                    ContextCompat.getDrawable(themedContext, R.drawable.bg_floating_delay_pill));
            delayHint.setTextColor(
                    ContextCompat.getColor(themedContext, R.color.text_floating_delay_pill));
        }
        refreshGoalCountdown(themedContext);
        TextView contentText = floatingView.findViewById(R.id.tv_content);
        if (contentText != null) {
            contentText.setTextColor(ContextCompat.getColor(themedContext, R.color.text_floating_primary));
        }
        View mottoDivider = floatingView.findViewById(R.id.divider_strict_reminder);
        if (mottoDivider != null) {
            mottoDivider.setBackgroundColor(
                    ContextCompat.getColor(themedContext, R.color.divider_floating_motto));
        }
        TextView unlockDurationText = floatingView.findViewById(R.id.tv_unlock_duration_hint);
        if (unlockDurationText != null) {
            unlockDurationText.setTextColor(
                    ContextCompat.getColor(themedContext, R.color.text_floating_muted));
        }
        updateStrictReminderDisplay();
        if (challengeManager != null) {
            challengeManager.onThemeChanged();
        }
    }

    public void onHintSourceChanged() {
        if (currentWindowApp != null) {
            updateFloatingWindowContent(currentWindowApp);
            prefetchReminderText(currentWindowApp);
        }
    }

    public void onReminderContentChanged() {
        if (textFetcher == null) {
            return;
        }
        textFetcher.onProviderConfigurationChanged();
        if (!appSettingsManager.isAnyAppUsingModelHintSource()) {
            goalReminderPrefetchGeneration++;
            awaitingGoalReminderRefresh = false;
            if (currentWindowApp != null) {
                updateFloatingWindowContent(currentWindowApp);
            }
            return;
        }
        // 用户改目标：进入待刷新态，悬浮窗展示占位文案直至新文字预取完成
        awaitingGoalReminderRefresh = true;
        final int generation = ++goalReminderPrefetchGeneration;
        if (currentWindowApp != null) {
            updateFloatingWindowContent(currentWindowApp);
        }
        textFetcher.fetchLatestText(new TextFetcher.OnTextFetchListener() {
            @Override
            public void onTextFetched(String text) {
                onGoalReminderPrefetchDone(generation);
            }

            @Override
            public void onFetchError(String error) {
                onGoalReminderPrefetchDone(generation);
            }
        });
    }

    /**
     * 改目标预取完成（成功或失败）后的回填：清除待刷新态并用新文字（或兜底缓存）刷新悬浮窗。
     * 仅处理最新一次改目标触发的预取，过期回调直接忽略，避免连续改目标时误清占位态。
     * 与正常展示一致：替换文字后触发下次预取，为下一次展示准备新文案。
     */
    private void onGoalReminderPrefetchDone(int generation) {
        if (generation != goalReminderPrefetchGeneration) {
            return;
        }
        awaitingGoalReminderRefresh = false;
        if (currentWindowApp != null) {
            updateFloatingWindowContent(currentWindowApp);
            prefetchReminderText(currentWindowApp);
        }
    }

    public void onReminderProviderChanged() {
        onReminderContentChanged();
    }
    
    /**
     * 微信免答题关闭悬浮窗：开启延迟解除屏蔽时采用二次关闭机制，
     * 首次点击提示等待配置秒数，到期后恢复关闭按钮可点击（提示文字保持不变），再次点击后关闭。
     */
    private void handleWechatQuizFreeCloseRequest() {
        if (wechatUnblockCloseState == WechatUnblockCloseState.WAITING) {
            return;
        }
        if (wechatUnblockCloseState == WechatUnblockCloseState.READY) {
            cancelWechatUnblockClose();
            if (listener != null) {
                listener.onChallengeCorrect();
            }
            return;
        }
        int delaySeconds = appSettingsManager.getEffectiveWechatUnblockDelaySeconds();
        if (delaySeconds <= 0 || floatingView == null) {
            if (listener != null) {
                listener.onChallengeCorrect();
            }
            return;
        }

        wechatUnblockCloseState = WechatUnblockCloseState.WAITING;
        Button closeButton = floatingView.findViewById(R.id.btn_close);
        if (closeButton != null) {
            closeButton.setEnabled(false);
            closeButton.setAlpha(0.45f);
        }
        TextView delayHint = floatingView.findViewById(R.id.tv_unblock_delay_hint);
        if (delayHint != null) {
            delayHint.setText(context.getString(R.string.close_delay_wait_hint, delaySeconds));
            delayHint.setVisibility(View.VISIBLE);
        }

        wechatUnblockCloseRunnable = () -> {
            wechatUnblockCloseRunnable = null;
            if (!isFloatingWindowVisible
                    || floatingView == null
                    || windowSuspensionState.isSuspended()
                    || currentWindowApp == null
                    || !CustomAppManager.WECHAT_PACKAGE.equals(
                            currentWindowApp.getPackageName())) {
                cancelWechatUnblockClose();
                return;
            }
            wechatUnblockCloseState = WechatUnblockCloseState.READY;
            Button readyCloseButton = floatingView.findViewById(R.id.btn_close);
            if (readyCloseButton != null) {
                readyCloseButton.setEnabled(true);
                readyCloseButton.setAlpha(1.0f);
            }
        };
        handler.postDelayed(wechatUnblockCloseRunnable, delaySeconds * 1000L);
    }

    private void cancelWechatUnblockClose() {
        if (wechatUnblockCloseRunnable != null) {
            handler.removeCallbacks(wechatUnblockCloseRunnable);
            wechatUnblockCloseRunnable = null;
        }
        wechatUnblockCloseState = WechatUnblockCloseState.IDLE;
        if (floatingView != null) {
            TextView delayHint = floatingView.findViewById(R.id.tv_unblock_delay_hint);
            if (delayHint != null) {
                delayHint.setText("");
                delayHint.setVisibility(View.GONE);
            }
            Button closeButton = floatingView.findViewById(R.id.btn_close);
            if (closeButton != null) {
                closeButton.setEnabled(true);
                closeButton.setAlpha(1.0f);
            }
        }
    }

    /**
     * 点击关闭悬浮窗进入答题验证：开启「延迟答题」时采用与微信免答题相同的二次关闭机制，
     * 首次点击禁用关闭按钮并提示等待配置秒数，到期后恢复关闭按钮可点击（提示文字保持不变），
     * 再次点击关闭后展示题目。
     */
    private void handleChallengeCloseRequest() {
        if (challengeCloseDelayState == ChallengeCloseDelayState.WAITING
                || challengeManager == null) {
            return;
        }
        if (challengeCloseDelayState == ChallengeCloseDelayState.READY) {
            cancelPendingChallengeShow();
            showChallengeNow();
            return;
        }
        if (challengeManager.isChallengeActive()) {
            handleActiveChallengeRerollRequest();
            return;
        }
        int delaySeconds = challengeSettingsManager.getEffectiveChallengeShowDelaySeconds();
        if (delaySeconds <= 0 || floatingView == null) {
            showChallengeNow();
            return;
        }

        challengeCloseDelayState = ChallengeCloseDelayState.WAITING;
        Button closeButton = floatingView.findViewById(R.id.btn_close);
        if (closeButton != null) {
            closeButton.setEnabled(false);
            closeButton.setAlpha(0.45f);
        }
        TextView delayHint = floatingView.findViewById(R.id.tv_unblock_delay_hint);
        if (delayHint != null) {
            delayHint.setText(context.getString(R.string.close_delay_wait_hint, delaySeconds));
            delayHint.setVisibility(View.VISIBLE);
        }

        challengeShowDelayRunnable = () -> {
            challengeShowDelayRunnable = null;
            if (!isFloatingWindowVisible
                    || floatingView == null
                    || windowSuspensionState.isSuspended()
                    || challengeManager == null) {
                cancelPendingChallengeShow();
                return;
            }
            challengeCloseDelayState = ChallengeCloseDelayState.READY;
            Button readyCloseButton = floatingView.findViewById(R.id.btn_close);
            if (readyCloseButton != null) {
                readyCloseButton.setEnabled(true);
                readyCloseButton.setAlpha(1.0f);
            }
        };
        handler.postDelayed(challengeShowDelayRunnable, delaySeconds * 1000L);
    }

    private void showChallengeNow() {
        InputMethodPackageManager.getInstance().registerEnabledInputMethods(context);
        challengeManager.showChallenge();
    }

    /**
     * 答题界面展示期间点击右上角「关闭」：推理题（含混合题的非算术分支）采用固定 5 秒二次确认机制，
     * 避免无限免费换题——首次点击禁用关闭按钮并在标题位提示等待 5 秒，到期后恢复按钮可点击
     * （提示文字保持不变），再次点击后切换新题；算术题则保持原行为，点击立即换题。
     */
    private void handleActiveChallengeRerollRequest() {
        if (challengeManager == null
                || !challengeManager.isChallengeActive()
                || challengeManager.isTransitioningAnswer()) {
            return;
        }
        if (challengeManager.isCurrentArithmeticChallenge()) {
            cancelPendingChallengeReroll();
            showChallengeNow();
            return;
        }
        if (challengeRerollDelayState == ChallengeRerollDelayState.WAITING) {
            return;
        }
        if (challengeRerollDelayState == ChallengeRerollDelayState.READY) {
            cancelPendingChallengeReroll();
            showChallengeNow();
            return;
        }
        if (floatingView == null) {
            return;
        }

        challengeRerollDelayState = ChallengeRerollDelayState.WAITING;
        Button closeButton = floatingView.findViewById(R.id.btn_close);
        if (closeButton != null) {
            closeButton.setEnabled(false);
            closeButton.setAlpha(0.45f);
        }
        challengeManager.setRerollWaitHint(context.getString(
                R.string.challenge_reroll_delay_wait_hint, CHALLENGE_REROLL_DELAY_SECONDS));

        challengeRerollDelayRunnable = () -> {
            challengeRerollDelayRunnable = null;
            if (!isFloatingWindowVisible
                    || floatingView == null
                    || windowSuspensionState.isSuspended()
                    || challengeManager == null
                    || !challengeManager.isChallengeActive()
                    || challengeManager.isTransitioningAnswer()) {
                cancelPendingChallengeReroll();
                return;
            }
            challengeRerollDelayState = ChallengeRerollDelayState.READY;
            Button readyCloseButton = floatingView.findViewById(R.id.btn_close);
            if (readyCloseButton != null) {
                readyCloseButton.setEnabled(true);
                readyCloseButton.setAlpha(1.0f);
            }
        };
        handler.postDelayed(challengeRerollDelayRunnable, CHALLENGE_REROLL_DELAY_SECONDS * 1000L);
    }

    private void cancelPendingChallengeReroll() {
        if (challengeRerollDelayRunnable == null
                && challengeRerollDelayState == ChallengeRerollDelayState.IDLE) {
            return;
        }
        if (challengeRerollDelayRunnable != null) {
            handler.removeCallbacks(challengeRerollDelayRunnable);
            challengeRerollDelayRunnable = null;
        }
        challengeRerollDelayState = ChallengeRerollDelayState.IDLE;
        if (challengeManager != null) {
            challengeManager.setRerollWaitHint(null);
        }
        if (floatingView != null
                && challengeCloseDelayState != ChallengeCloseDelayState.WAITING
                && leisureCloseDelayState != LeisureCloseDelayState.WAITING
                && wechatUnblockCloseState != WechatUnblockCloseState.WAITING) {
            Button closeButton = floatingView.findViewById(R.id.btn_close);
            if (closeButton != null) {
                closeButton.setEnabled(true);
                closeButton.setAlpha(1.0f);
            }
        }
    }

    private void cancelPendingChallengeShow() {
        if (challengeShowDelayRunnable == null
                && challengeCloseDelayState == ChallengeCloseDelayState.IDLE) {
            return;
        }
        if (challengeShowDelayRunnable != null) {
            handler.removeCallbacks(challengeShowDelayRunnable);
            challengeShowDelayRunnable = null;
        }
        challengeCloseDelayState = ChallengeCloseDelayState.IDLE;
        resetChallengeDelayUi();
    }

    private void resetChallengeDelayUi() {
        if (floatingView == null) {
            return;
        }
        TextView delayHint = floatingView.findViewById(R.id.tv_unblock_delay_hint);
        if (delayHint != null) {
            delayHint.setText("");
            delayHint.setVisibility(View.GONE);
        }
        Button closeButton = floatingView.findViewById(R.id.btn_close);
        if (closeButton != null) {
            closeButton.setEnabled(true);
            closeButton.setAlpha(1.0f);
        }
    }

    /**
     * 免答题待触发（首个 APP 关闭悬浮窗）时采用固定 5 秒二次关闭机制：
     * 首次点击禁用关闭按钮并提示等待 5 秒，到期后恢复按钮可点击（提示文字保持不变），
     * 再次点击后正式激活免答题并关闭悬浮窗。
     *
     * @return true 表示本次点击已由免答题关闭流程消费；false 表示最终激活失败，需回退常规关闭流程
     */
    private boolean handleArmedLeisureCloseRequest() {
        if (leisureCloseDelayState == LeisureCloseDelayState.WAITING) {
            return true;
        }
        if (leisureCloseDelayState == LeisureCloseDelayState.READY) {
            cancelPendingLeisureClose();
            return dispatchArmedLeisureClose();
        }
        if (floatingView == null) {
            return dispatchArmedLeisureClose();
        }
        if (challengeManager != null && challengeManager.isChallengeActive()) {
            challengeManager.hideChallenge();
        }
        cancelPendingChallengeReroll();
        cancelPendingChallengeShow();
        cancelWechatUnblockClose();

        leisureCloseDelayState = LeisureCloseDelayState.WAITING;
        Button closeButton = floatingView.findViewById(R.id.btn_close);
        if (closeButton != null) {
            closeButton.setEnabled(false);
            closeButton.setAlpha(0.45f);
        }
        TextView delayHint = floatingView.findViewById(R.id.tv_unblock_delay_hint);
        if (delayHint != null) {
            delayHint.setText(context.getString(
                    R.string.close_delay_wait_hint, LEISURE_FIRST_CLOSE_DELAY_SECONDS));
            delayHint.setVisibility(View.VISIBLE);
        }

        leisureCloseDelayRunnable = () -> {
            leisureCloseDelayRunnable = null;
            if (!isFloatingWindowVisible
                    || floatingView == null
                    || windowSuspensionState.isSuspended()
                    || leisureTimeManager == null
                    || !shouldRequireLeisureCloseDelay(
                            leisureTimeManager.isLeisureTimeArmed(),
                            leisureTimeManager.isAnyLeisureTimeActive())) {
                cancelPendingLeisureClose();
                return;
            }
            leisureCloseDelayState = LeisureCloseDelayState.READY;
            Button readyCloseButton = floatingView.findViewById(R.id.btn_close);
            if (readyCloseButton != null) {
                readyCloseButton.setEnabled(true);
                readyCloseButton.setAlpha(1.0f);
            }
        };
        handler.postDelayed(leisureCloseDelayRunnable, LEISURE_FIRST_CLOSE_DELAY_SECONDS * 1000L);
        return true;
    }

    private boolean dispatchArmedLeisureClose() {
        if (listener == null || leisureTimeManager == null) {
            return false;
        }
        if (leisureTimeManager.isLeisureTimeArmed(LeisureTimeManager.LeisureMode.RELAXED)
                && listener.onLeisureTimeCloseRequested(
                        leisureTimeManager.getSelectedRelaxedSlot())) {
            Log.d(TAG, "宽松休闲待触发，按设置槽位免答题关闭悬浮窗");
            return true;
        }
        if (leisureTimeManager.isLeisureTimeArmed()
                && listener.onLeisureTimeCloseRequested(null)) {
            Log.d(TAG, "使用休闲时刻免答题关闭悬浮窗");
            return true;
        }
        return false;
    }

    private void cancelPendingLeisureClose() {
        if (leisureCloseDelayRunnable == null
                && leisureCloseDelayState == LeisureCloseDelayState.IDLE) {
            return;
        }
        if (leisureCloseDelayRunnable != null) {
            handler.removeCallbacks(leisureCloseDelayRunnable);
            leisureCloseDelayRunnable = null;
        }
        leisureCloseDelayState = LeisureCloseDelayState.IDLE;
        resetChallengeDelayUi();
    }

    public boolean isFloatingWindowVisible() {
        return isFloatingWindowVisible;
    }

    public CustomApp getCurrentWindowApp() {
        return currentWindowApp;
    }
    
    public ChallengeManager getChallengeManager() {
        return challengeManager;
    }

    public boolean isSuspendedForPageTransition() {
        return windowSuspensionState.hasReason(WindowSuspensionState.Reason.PAGE_TRANSITION);
    }
    
    public void cleanup() {
        hideFloatingWindow();
    }
}
