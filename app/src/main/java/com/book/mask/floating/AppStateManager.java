package com.book.mask.floating;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import com.book.mask.constant.Const;
import com.book.mask.config.CustomApp;
import com.book.mask.config.CustomAppManager;
import com.book.mask.config.Share;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.personalize.ScheduleManager;
import com.book.mask.util.DateUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * 应用状态管理器
 * 负责应用状态检测、文本内容检测、定时器管理等
 */
public class AppStateManager {
    private static final String TAG = "AppStateManager";
    private static final String SYSTEM_UI_PACKAGE = "com.android.systemui";
    private static final long UNKNOWN_PACKAGE_RETRY_DELAY_MS = 150;

    private AccessibilityService service;
    private Handler handler;
    private Handler autoShowHandler;
    private RelaxManager relaxManager;
    private LeisureTimeManager leisureTimeManager;
    private AppSettingsManager appSettingsManager;
    private ScheduleManager scheduleManager;
    private AccessibilityWindowInspector windowInspector;
    private boolean lastScheduleActiveState = true;
    private final Runnable scheduleBoundaryRunnable =
            () -> syncScheduleStateAndBoundaryTimer("schedule_boundary_timer", false);

    // 应用状态相关
    private CustomApp currentActiveApp = null;
    private long wechatBlockDueAtMs = 0;
    private long wechatBlockResumeUntilMs = 0;
    private final Runnable wechatBlockCheck =
            () -> checkTextContentOptimized(false, "wechat_delay_timer");
    private long contentCheckBurstStartedAt = 0;
    private String pendingContentCheckSource = "unknown";
    private Runnable pendingPackageConfirmation;
    private long packageConfirmationGeneration = 0;
    private boolean suspendedForSystemUi = false;
    private PendingPackageTransition pendingPackageTransition;
    private Runnable pendingPackageTransitionStep;
    private long packageTransitionGeneration = 0;
    private long packageDetectPauseUtil = 0;
    private Runnable floatingShowPackageDetectionResumeRunnable;
    private Runnable pendingBackgroundWindowRecheck;
    private final Map<String, Boolean> lastDetectionNotTarget = new HashMap<>();
    private final Map<String, Boolean> detectBeforeShowOnNextEntry = new HashMap<>();

    private static final class PendingPackageTransition {
        private final CustomApp targetApp;

        private PendingPackageTransition(CustomApp targetApp) {
            this.targetApp = targetApp;
        }
    }

    // 定时器相关（按包名索引，避免 CustomApp 实例替换导致键失配）
    private final Map<String, Runnable> appTimers = new HashMap<>();
    private final Runnable windowLeisureExpiryRunnable = this::handleWindowLeisureExpiry;
    private Runnable contentCheckRunnable;
    
    // 应用状态检测增强
    private Handler appStateHandler;
    private Runnable appStateCheckRunnable;
    private long lastAppStateCheckTime = 0;
    private boolean isAppStatePollingActive = false;
    
    // 回调接口
    private OnAppStateListener listener;
    
    public interface OnAppStateListener {
        void onAppStateChanged(CustomApp app, boolean isTargetInterface);
        void onTargetPackageEnteredBeforeContentCheck(CustomApp app);
        void onAppLeft(CustomApp app);
        void onTargetPackageTransitionLeft(CustomApp app);
        void onSystemUiSuspensionChanged(boolean suspended);
        void onScheduleInactive();
        void onTimerTriggered(CustomApp app);
        boolean isChallengeActive();
    }
    
    public AppStateManager(AccessibilityService service,
                           RelaxManager relaxManager,
                           LeisureTimeManager leisureTimeManager) {
        this.service = service;
        this.relaxManager = relaxManager;
        this.leisureTimeManager = leisureTimeManager;
        this.appSettingsManager = new AppSettingsManager(service);
        this.scheduleManager = new ScheduleManager(service);
        this.windowInspector = new AccessibilityWindowInspector(service);
        this.handler = new Handler(Looper.getMainLooper());
        this.autoShowHandler = new Handler(Looper.getMainLooper());
        this.lastScheduleActiveState = scheduleManager.isAntiAddictionActiveNow();
    }
    
    public void setOnAppStateListener(OnAppStateListener listener) {
        this.listener = listener;
    }

    /**
     * 处理无障碍事件
     */
    public void handleAccessibilityEvent(AccessibilityEvent event) {
        if (!isScheduleActiveNow()) {
            return;
        }
        // 情况 1：窗口状态变化（包名变化）
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            handleWindowStateChanged(event);
        // 情况 2：界面内容变化
        } else if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            handleWindowContentChanged(event);
        }
    }

    private void handleWindowStateChanged(AccessibilityEvent event) {
        // 包名防抖暂停期间忽略窗口事件
        if (isPackageDetectPaused()) {
            return;
        }
        String packageName = windowInspector.extractObservablePackageName(
                event, shouldObserveOwnAppAsLeave());
        if (packageName == null) {
            return;
        }
        String foregroundPackage = resolveForegroundPackage(packageName);
        if (foregroundPackage == null) {
            return;
        }
        handleObservedPackage(foregroundPackage, "窗口事件");
    }

    /**
     * 窗口事件的包名只代表"哪个窗口发生了状态变化"，不代表"哪个 APP 在前台"：后台窗口
     * （典型如桌面被全屏遮挡后滞后数百毫秒才结算的 stop）同样带着自己的包名上报，直接采信
     * 会误判为离开目标 APP，把悬浮窗降级为暖态后又被复核拉回，表现为遮罩闪烁并空窗 1 秒余。
     * <p>
     * 因此仅在事件可能触发"离开目标 APP"时，才用活动窗口的根包名校正（进入方向不校验，
     * 以免活动窗口滞后拖慢悬浮窗抢先显示）：
     * <ul>
     *   <li>活动窗口不明确：沿用事件包名，宁可误判也不漏判离开，避免遮罩久留在桌面上；</li>
     *   <li>活动窗口仍是当前目标 APP：判为后台窗口事件并丢弃，另安排一次兜底复核；</li>
     *   <li>活动窗口是其他包名：以活动窗口为准，它比事件包名更贴近真实前台。</li>
     * </ul>
     *
     * @return 应交给 handleObservedPackage 的包名；null 表示本次事件应丢弃
     */
    private String resolveForegroundPackage(String eventPackage) {
        boolean mayLeaveCurrentTarget = currentActiveApp != null
                && !currentActiveApp.getPackageName().equals(eventPackage);
        if (!mayLeaveCurrentTarget) {
            return eventPackage;
        }

        String activePackage = windowInspector.getActiveRootPackage(shouldObserveOwnAppAsLeave());
        if (activePackage.isEmpty() || activePackage.equals(eventPackage)) {
            return eventPackage;
        }

        if (currentActiveApp.getPackageName().equals(activePackage)) {
            Log.d(TAG, "窗口事件包名 " + eventPackage + " 与活动窗口 " + activePackage
                    + " 不一致，判为后台窗口事件并忽略");
            scheduleBackgroundWindowEventRecheck();
            return null;
        }

        Log.d(TAG, "窗口事件包名 " + eventPackage + " 与活动窗口 " + activePackage
                + " 不一致，改以活动窗口包名为准");
        return activePackage;
    }

    /**
     * 丢弃疑似后台窗口事件后的兜底复核：万一活动窗口当时正滞后于真实切换，几百毫秒后即可纠正，
     * 不必等 2 秒轮询；复核时仍在目标 APP 则说明确为噪声，直接返回，不触发多余的页面检测。
     */
    private void scheduleBackgroundWindowEventRecheck() {
        if (pendingBackgroundWindowRecheck != null) {
            return;
        }

        pendingBackgroundWindowRecheck = () -> {
            pendingBackgroundWindowRecheck = null;
            String activePackage = windowInspector.getActiveRootPackage(shouldObserveOwnAppAsLeave());
            if (activePackage.isEmpty()
                    || (currentActiveApp != null
                    && currentActiveApp.getPackageName().equals(activePackage))) {
                return;
            }
            handleObservedPackage(activePackage, "后台窗口事件复核");
        };
        handler.postDelayed(pendingBackgroundWindowRecheck,
                Const.BACKGROUND_WINDOW_EVENT_RECHECK_DELAY_MS);
    }

    private void cancelBackgroundWindowEventRecheck() {
        if (pendingBackgroundWindowRecheck != null) {
            handler.removeCallbacks(pendingBackgroundWindowRecheck);
            pendingBackgroundWindowRecheck = null;
        }
    }

    private void handleWindowContentChanged(AccessibilityEvent event) {
        if (isDetectionPaused()) {
            return;
        }

        // 只在支持的APP中检测文本内容
        if (currentActiveApp != null && event.getPackageName() != null) {
            if (stillInHidePeriod()) {
                return;
            }
            String packageName = event.getPackageName().toString();
            if (currentActiveApp.getPackageName().equals(packageName)) {
                requestContentCheck("accessibility_content_changed");
            }
        }
    }

    /**
     * 合并同一轮页面变化，在页面稳定后检测；连续变化超过上限时强制执行一次。
     */
    private void requestContentCheck(String source) {
        long now = SystemClock.elapsedRealtime();
        if (contentCheckBurstStartedAt == 0) {
            contentCheckBurstStartedAt = now;
        }
        pendingContentCheckSource = source;

        if (contentCheckRunnable == null) {
            contentCheckRunnable = () -> {
                String triggerSource = pendingContentCheckSource;
                contentCheckBurstStartedAt = 0;
                pendingContentCheckSource = "unknown";
                checkTextContentOptimized(false, triggerSource);
            };
        }

        long burstElapsed = now - contentCheckBurstStartedAt;
        long maxWaitRemaining = Math.max(0, Const.CONTENT_CHECK_MAX_WAIT_MS - burstElapsed);
        long delayMillis = Math.min(Const.CONTENT_CHECK_DEBOUNCE_MS, maxWaitRemaining);
        handler.removeCallbacks(contentCheckRunnable);
        handler.postDelayed(contentCheckRunnable, delayMillis);
    }

    private void cancelPendingContentCheck() {
        contentCheckBurstStartedAt = 0;
        pendingContentCheckSource = "unknown";
        if (contentCheckRunnable != null) {
            handler.removeCallbacks(contentCheckRunnable);
        }
    }
    
    /**
     * 优化版本的文本内容检测
     */
    public void checkTextContentOptimized() {
        checkTextContentOptimized(false, "direct");
    }

    /**
     * 优化版本的文本内容检测
     * @param forceCheck 是否强制检查（用于定时器触发的情况）
     */
    public void checkTextContentOptimized(boolean forceCheck) {
        checkTextContentOptimized(forceCheck, forceCheck ? "timer_force_check" : "direct");
    }

    private void checkTextContentOptimized(boolean forceCheck, String triggerSource) {
        try {
            if (!isScheduleActiveNow()) {
                return;
            }
//            检测防抖中 / 无活跃APP / 数学题正展示
            if (shouldSkipTextCheck()) {
                return;
            }

            // 以持久化记录为准判断是否仍在解禁期限内
            if (stillInHidePeriod()) {
                ensureUnlockTimerScheduled(currentActiveApp);
                if (listener != null) {
                    listener.onAppLeft(currentActiveApp);
                }
                return;
            }
            boolean appManuallyHidden = Share.isAppManuallyHidden(currentActiveApp);

            String currentPackageName = currentActiveApp.getPackageName();
            if (CustomAppManager.WECHAT_PACKAGE.equals(currentPackageName)) {
                if (canShowWechatBlock()) {
                    dispatchAppStateChange(currentActiveApp, true, forceCheck, appManuallyHidden);
                }
                return;
            }
            if (currentActiveApp.isGlobalBlock()) {
                dispatchAppStateChange(currentActiveApp, true, forceCheck, appManuallyHidden);
                lastDetectionNotTarget.put(currentPackageName, false);
                Log.d(TAG, "全局屏蔽已开启，跳过页面关键词检测，APP="
                        + currentActiveApp.getAppName());
                return;
            }

            Log.d(TAG, "当前有活跃的目标 APP，开始文本检测，触发来源=" + triggerSource);
            TextScanDiagnostics diagnostics =
                    TextScanDiagnostics.createIfEnabled(triggerSource, currentPackageName);
            String targetWord = currentActiveApp.getTargetWord();
            boolean hasTargetWord = false;
            long rootStartNanos = SystemClock.elapsedRealtimeNanos();
            AccessibilityNodeInfo rootNode = service.getRootInActiveWindow();
            double rootElapsedMs = DateUtils.nanosToMillis(
                    SystemClock.elapsedRealtimeNanos() - rootStartNanos);
            if (rootNode != null) {
                long traversalStartNanos = SystemClock.elapsedRealtimeNanos();
                hasTargetWord = FloatHelper.findTargetText(
                        rootNode, targetWord, currentActiveApp.isLooseMatch(), diagnostics);
                double traversalElapsedMs = DateUtils.nanosToMillis(
                        SystemClock.elapsedRealtimeNanos() - traversalStartNanos);
                Log.d(TAG, "检测耗时：" + DateUtils.formatMillis(traversalElapsedMs / 1000.0));
                if (diagnostics != null) {
                    String rootPackageName = rootNode.getPackageName() == null
                            ? "null" : rootNode.getPackageName().toString();
                    diagnostics.log(rootPackageName, rootElapsedMs, traversalElapsedMs, hasTargetWord);
                }
                rootNode.recycle();
            } else {
                Log.d(TAG, "rootNode 为空");
                if (diagnostics != null) {
                    diagnostics.log("null", rootElapsedMs, 0, hasTargetWord);
                }
            }
            lastDetectionNotTarget.put(currentPackageName, !hasTargetWord);

            // 添加详细调试信息
            String appName = currentActiveApp.getAppName();
            Log.d(TAG, "文本检测结果: " + targetWord + "=" + hasTargetWord + ", APP=" + appName);
            dispatchAppStateChange(currentActiveApp, hasTargetWord, forceCheck, appManuallyHidden);
        } catch (Exception e) {
            Log.e(TAG, "优化版文本检测失败", e);
        }
    }

    private void dispatchAppStateChange(CustomApp app, boolean isTargetInterface,
                                        boolean forceCheck, boolean appManuallyHidden) {
        String currentInterface = isTargetInterface ? "target" : "not target";
        String lastAppState = Share.getAppState(app);
        if (!forceCheck && currentInterface.equals(lastAppState)) {
            Log.d(TAG, "界面状态无变化，跳过处理: " + currentInterface + " (APP: "
                    + app.getAppName() + ")");
            return;
        }

        if (!forceCheck) {
            Share.setAppState(app, currentInterface);
            Log.d(TAG, "界面变化检测: " + currentInterface + " (APP: "
                    + app.getAppName() + ")");
        } else {
            Log.d(TAG, "强制检查模式 - 界面: " + currentInterface + " (APP: "
                    + app.getAppName() + ")");
        }

        if (isTargetInterface) {
            Log.d(TAG, "检测到目标界面 - APP: " + app.getAppName()
                    + ", 手动隐藏状态: " + appManuallyHidden + ", 强制检查: " + forceCheck);
        }
        if (listener != null) {
            listener.onAppStateChanged(app, isTargetInterface);
        }
    }

    /**
     * 是否应跳过本次文本检测（检测防抖中 / 无活跃APP / 数学题正展示）
     */
    private boolean shouldSkipTextCheck() {
        if (isDetectionPaused()) {
            Log.v(TAG, "休闲或防抖尚未结束，暂停页面关键词检测");
            return true;
        }
        if (currentActiveApp == null) {
            Log.d(TAG, "没有活跃的APP，跳过文本检测");
            return true;
        }
        if (listener != null && listener.isChallengeActive()) {
            Log.d(TAG, "答题界面正展示，暂停检测");
            return true;
        }
        return false;
    }

    public boolean isAppUnlocked(CustomApp app) {
        return isAppStillInHidePeriod(app);
    }

    private boolean stillInHidePeriod() {
        return isAppStillInHidePeriod(currentActiveApp);
    }

    private boolean isAppStillInHidePeriod(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return false;
        }
        if (leisureTimeManager != null
                && leisureTimeManager.isAppUnlockedByWindowLeisure(app.getPackageName())) {
            Share.setAppManuallyHidden(app, true);
            return true;
        }
        // 用持久化的关闭时间 + 间隔，判断是否仍在解禁期限内
        long remainingMillis = relaxManager.getRecordedRemainingTime(app);
        if (remainingMillis > 0) {
            Share.setAppManuallyHidden(app, true);
            return true;
        }
        cancelTimer(app);
        relaxManager.settlePendingStrictResetIfExpired(app);
        if (Share.isAppManuallyHidden(app)) {
            Log.d(TAG, "手动隐藏已超期: " + app.getAppName());
            Share.setAppManuallyHidden(app, false);
        }
        return false;
    }

    private static boolean isSameApp(CustomApp first, CustomApp second) {
        if (first == second) {
            return true;
        }
        if (first == null || second == null) {
            return false;
        }
        String firstPkg = first.getPackageName();
        return firstPkg != null && firstPkg.equals(second.getPackageName());
    }

    private CustomApp resolveLatestApp(CustomApp fallback) {
        if (fallback == null || fallback.getPackageName() == null) {
            return fallback;
        }
        CustomApp latest = CustomAppManager.getInstance()
                .getAppByPackageName(fallback.getPackageName());
        return latest != null ? latest : fallback;
    }

    /**
     * 创建定时器任务
     */
    private Runnable createTimerTask(CustomApp app) {
        String packageName = app.getPackageName();

        Runnable nextShowTask = () -> {
            appTimers.remove(packageName);
            CustomApp appForTimer = resolveLatestApp(app);
            Log.d(TAG, appForTimer + " 到达预期时间");
            if (appForTimer == null) {
                return;
            }

            if (!isScheduleActiveNow()) {
                Log.d(TAG, "当前处于非防沉迷时段，跳过解禁到期恢复弹窗");
                Share.setAppManuallyHidden(appForTimer, false);
                relaxManager.settlePendingStrictResetIfExpired(appForTimer);
                return;
            }

            long remainingMillis = relaxManager.getRecordedRemainingTime(appForTimer);
            if (remainingMillis > 0) {
                // uptimeMillis 定时器可能因休眠/校时提前或偏差触发，以持久化时间为准补足剩余时间
                scheduleTimer(appForTimer, remainingMillis);
                Log.d(TAG, "解禁尚未到期，重新对齐定时器，APP=" + appForTimer.getAppName()
                        + "，剩余 " + remainingMillis + "ms");
                return;
            }

            if (leisureTimeManager != null
                    && leisureTimeManager.isRelaxedWindowAccumulatedActive()) {
                if (leisureTimeManager.isAppUnlockedByWindowLeisure(appForTimer.getPackageName())) {
                    Log.d(TAG, "窗口累计免答题生效中，APP " + appForTimer.getAppName()
                            + " 由窗口累计到期任务接管恢复");
                    return;
                }
            } else {
                long leisureRemainingMillis =
                        leisureTimeManager.getMaxLeisureTimeRemainingMillis();
                if (leisureTimeManager.isAnyLeisureTimeActive() && leisureRemainingMillis > 0) {
                    scheduleTimer(appForTimer, leisureRemainingMillis + 100);
                    Log.d(TAG, "休闲时刻进行中，APP " + appForTimer.getAppName()
                            + " 的自动显示定时器顺延至休闲结束");
                    return;
                }
            }

            boolean beforeState = Share.isAppManuallyHidden(appForTimer);
            String timerAppName = appForTimer.getAppName();
            Log.d(TAG, "定时器触发 - APP: " + timerAppName + ", 设置前手动隐藏状态: " + beforeState);

            Share.setAppManuallyHidden(appForTimer, false);
            if (relaxManager.settlePendingStrictResetIfExpired(appForTimer)) {
                Log.d(TAG, "APP " + timerAppName + " 宽松版已切换到严格版");
            }

            boolean afterState = Share.isAppManuallyHidden(appForTimer);
            Log.d(TAG, "解除APP " + timerAppName + " 的手动隐藏状态 - 设置后状态: " + afterState);

            // 检查当前是否在该APP中，如果是则尝试显示悬浮窗
            if (isSameApp(currentActiveApp, appForTimer)) {
                // 重新检测内容并显示悬浮窗
                Log.d(TAG, "开始重新检测内容 - APP: " + timerAppName);
                checkTextContentOptimized(true); // 使用强制检查模式
                Log.d(TAG, "自动重新显示悬浮窗 - 重新检测内容完成 - APP: " + timerAppName);
            } else {
                String currentAppName = currentActiveApp != null ? currentActiveApp.getAppName() : "null";
                Log.d(TAG, "自动重新显示条件不满足 - 当前APP: " + currentAppName + ", 定时器APP: " + timerAppName + " (用户可能已离开该APP)");
            }

            if (listener != null) {
                listener.onTimerTriggered(appForTimer);
            }
        };
        return nextShowTask;
    }

    /**
     * 启动定时器
     */
    public void startTimer(CustomApp app, long interval) {
        scheduleTimer(app, interval);
    }

    /**
     * 启动免答题解禁定时器；到期时不消耗或重置该 APP 的宽松版。
     */
    public void startLeisureTimer(CustomApp app, long interval) {
        scheduleTimer(app, interval);
    }

    public void syncUnlockTimer(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return;
        }
        long remainingMillis = relaxManager.getRecordedRemainingTime(app);
        if (remainingMillis > 0) {
            scheduleTimer(app, remainingMillis);
        } else {
            cancelTimer(app);
        }
    }

    private void ensureUnlockTimerScheduled(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return;
        }
        if (!appTimers.containsKey(app.getPackageName())) {
            syncUnlockTimer(app);
        }
    }

    private void cancelTimer(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return;
        }
        Runnable existing = appTimers.remove(app.getPackageName());
        if (existing != null && autoShowHandler != null) {
            autoShowHandler.removeCallbacks(existing);
        }
    }

    public void cancelAllUnlockTimers() {
        if (autoShowHandler != null && appTimers != null) {
            for (Runnable timer : appTimers.values()) {
                autoShowHandler.removeCallbacks(timer);
            }
            appTimers.clear();
        }
    }

    /**
     * 服务连接时恢复仍在有效期内的解禁状态与到期定时器，并结算离线期间已到期的宽松回退。
     */
    public void restoreActiveUnlockStates() {
        for (CustomApp app : CustomAppManager.getInstance().getAllApps()) {
            if (app == null || app.getPackageName() == null) {
                continue;
            }
            if (leisureTimeManager != null
                    && leisureTimeManager.isAppUnlockedByWindowLeisure(app.getPackageName())) {
                Share.setAppManuallyHidden(app, true);
                Log.d(TAG, "恢复窗口累计免答题解禁状态: " + app.getAppName());
                continue;
            }
            long remainingMillis = relaxManager.getRecordedRemainingTime(app);
            if (remainingMillis > 0) {
                Share.setAppManuallyHidden(app, true);
                scheduleTimer(app, remainingMillis);
                Log.d(TAG, "恢复APP解禁状态与定时器: " + app.getAppName()
                        + ", 剩余 " + remainingMillis + "ms");
            } else {
                Share.setAppManuallyHidden(app, false);
                relaxManager.settlePendingStrictResetIfExpired(app);
            }
        }
        syncWindowLeisureAccumulation("restore_active_unlock_states");
    }

    private void scheduleTimer(CustomApp app, long interval) {
        if (app == null || app.getPackageName() == null) {
            return;
        }
        String packageName = app.getPackageName();
        cancelTimer(app);

        // 创建新的定时任务
        Runnable nextShowTask = createTimerTask(app);

        // 使用当前的时间间隔安排下次显示
        autoShowHandler.postDelayed(nextShowTask, Math.max(0L, interval));
        appTimers.put(packageName, nextShowTask);

        String intervalText = RelaxManager.getIntervalDisplayText((int)(interval / 1000));
        Log.d(TAG, "计划在" + intervalText + "后自动重新显示悬浮窗 (APP: " + app.getAppName() + ")");
    }
    
    /**
     * 初始化应用状态检测增强机制
     */
    public void initAppStateEnhancement() {
        appStateHandler = new Handler(Looper.getMainLooper());
        
        appStateCheckRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isAppStatePollingActive) {
                    return;
                }
                long currentTime = SystemClock.elapsedRealtime();
                if (currentTime - lastAppStateCheckTime >= Const.APP_STATE_CHECK_INTERVAL) {
                    lastAppStateCheckTime = currentTime;
                    
                    // 检查当前前台应用状态
                    checkCurrentAppState();
                }
                
                // 继续循环检查
                if (isAppStatePollingActive) {
                    appStateHandler.postDelayed(this, Const.APP_STATE_CHECK_INTERVAL);
                }
            }
        };
        
        // 仅亮屏交互且处于防沉迷生效时段时启动 2 秒兜底轮询，息屏或非生效时段零轮询
        syncScheduleStateAndBoundaryTimer("init", false);
        Log.d(TAG, "应用状态检测增强机制已启动");
    }

    public boolean isScheduleActiveNow() {
        return scheduleManager == null || scheduleManager.isAntiAddictionActiveNow();
    }

    /**
     * 同步时段模式生效状态，并维护单一精准边界切换定时器。
     *
     * <p>非生效时段内暂停 2 秒轮询并彻底移除悬浮窗（含暖窗口与答题层）；
     * 保留哨兵窗静态挂载以防国产 ROM 冻结进程。亮屏时仅挂一个指向下一边界时刻的延迟任务，
     * 息屏时移除该任务实现零额外唤醒。
     */
    public void syncScheduleStateAndBoundaryTimer(String reason, boolean forceCheckWhenActive) {
        if (handler == null || scheduleManager == null) {
            return;
        }
        handler.removeCallbacks(scheduleBoundaryRunnable);

        long now = System.currentTimeMillis();
        boolean activeNow = scheduleManager.isAntiAddictionActiveAt(now);
        boolean enteredActive = !lastScheduleActiveState && activeNow;
        lastScheduleActiveState = activeNow;

        if (!activeNow) {
            pauseAppStatePolling();
            cancelPendingContentCheck();
            cancelPendingPackageConfirmation();
            cancelPackageTransition();
            cancelBackgroundWindowEventRecheck();
            clearWechatBlockDelay();
            if (leisureTimeManager != null) {
                leisureTimeManager.clearArmedIfPresent();
            }
            if (currentActiveApp != null) {
                confirmCurrentAppLeft(reason, true);
            }
            setSuspendedForSystemUi(false);
            if (listener != null) {
                listener.onScheduleInactive();
            }
            Log.d(TAG, "进入非防沉迷时段(" + reason + ")，已暂停轮询并移除悬浮窗");
        } else {
            boolean interactive = isDeviceInteractive();
            if (interactive) {
                resumeAppStatePolling();
            }
            if ((enteredActive || forceCheckWhenActive) && isDeviceInteractiveAndUnlocked()) {
                Log.d(TAG, "进入/刷新防沉迷时段(" + reason + ")，立即检查前台应用");
                checkCurrentAppState();
            }
        }

        // 仅亮屏交互态且启用时段模式时挂载单一精准边界定时器
        if (isDeviceInteractive() && scheduleManager.isScheduleModeEnabled()) {
            long nextBoundary = scheduleManager.getNextBoundaryMillis(now);
            if (nextBoundary > now) {
                long delayMs = (nextBoundary - now) + 50L;
                handler.postDelayed(scheduleBoundaryRunnable, delayMs);
                Log.d(TAG, "已挂载下一时段边界定时器(" + reason + "): delayMs=" + delayMs);
            }
        }
        syncWindowLeisureAccumulation("schedule_" + reason);
    }

    public void onScheduleConfigChanged() {
        syncScheduleStateAndBoundaryTimer("schedule_config_changed", true);
    }

    public void onSystemTimeChanged() {
        restoreActiveUnlockStates();
        syncScheduleStateAndBoundaryTimer("system_time_changed", true);
        syncWindowLeisureAccumulation("system_time_changed");
    }

    private void resumeAppStatePolling() {
        if (appStateHandler == null || appStateCheckRunnable == null || isAppStatePollingActive) {
            return;
        }
        appStateHandler.removeCallbacks(appStateCheckRunnable);
        isAppStatePollingActive = true;
        appStateHandler.postDelayed(appStateCheckRunnable, Const.APP_STATE_CHECK_INTERVAL);
    }

    private void pauseAppStatePolling() {
        isAppStatePollingActive = false;
        if (appStateHandler != null && appStateCheckRunnable != null) {
            appStateHandler.removeCallbacks(appStateCheckRunnable);
        }
    }

    private boolean isDeviceInteractive() {
        PowerManager powerManager = service.getSystemService(PowerManager.class);
        return powerManager == null || powerManager.isInteractive();
    }
    
    /**
     * 检查当前前台应用状态
     */
    private void checkCurrentAppState() {
        try {
            if (isPackageDetectPaused()) {
                return;
            }

            // 答题期间只暂停页面关键词扫描，前台包名检测必须继续运行。
            // 否则离开目标 APP 的窗口事件一旦漏报，悬浮窗会永久停留并继续接收桌面触摸。
            // 获取当前窗口信息
            String currentPackage = windowInspector.getActiveRootPackage(shouldObserveOwnAppAsLeave());
            Log.d(TAG, "定时轮询包名: " + currentPackage);
            handleObservedPackage(currentPackage, "定时轮询");
        } catch (Exception e) {
            Log.w(TAG, "应用状态检测出错", e);
        }
    }

    /**
     * 所有包名观察统一进入这里，避免窗口事件和定时轮询采用不同的离开规则。
     */
    private void handleObservedPackage(String packageName, String source) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        if (!isScheduleActiveNow()) {
            return;
        }
        if (isPackageDetectPaused()) {
            Log.v(TAG, source + "处于悬浮窗显示防抖阶段，忽略包名变化: " + packageName);
            return;
        }

        if (pendingPackageTransition != null) {
            Log.v(TAG, source + "等待 300ms 包名复核，忽略中间包名事件: " + packageName);
            return;
        }

        // SystemUI 沿用原有的延迟确认及 View 暂停/恢复逻辑（未遮挡微信或已解禁应用切入本应用时按离开处理）。
        if (currentActiveApp != null
                && SYSTEM_UI_PACKAGE.equals(packageName)
                && !shouldObserveOwnAppAsLeave()) {
            schedulePackageConfirmation(source, Const.SYSTEM_UI_CONFIRM_DELAY_MS);
            return;
        }

        boolean leavesCurrentTargetWithVisibleFloatingWindow = currentActiveApp != null
                && !currentActiveApp.getPackageName().equals(packageName)
                && Share.isFloatingWindowVisible
                && !suspendedForSystemUi;
        if (leavesCurrentTargetWithVisibleFloatingWindow) {
            startPackageTransitionConfirmation(source);
            return;
        }

        cancelPendingPackageConfirmation();
        applyConfirmedPackage(packageName, source);
        setSuspendedForSystemUi(false);
    }

    private void startPackageTransitionConfirmation(String source) {
        if (currentActiveApp == null || pendingPackageTransition != null) {
            return;
        }

        cancelPendingPackageConfirmation();
        cancelPendingContentCheck();

        if (!Const.PACKAGE_TRANSITION_RECHECK_ENABLED) {
            Log.d(TAG, source + "第300ms复核机制已关闭，离开目标 APP 立即隐藏悬浮窗");
            confirmCurrentAppLeft("离开 APP 且复核已关闭", true);
            setSuspendedForSystemUi(false);
            return;
        }

        if (windowInspector.isAnimationDisabled()) {
            Log.d(TAG, source + "系统已关闭过渡动画，跳过 300ms 复核，直接隐藏悬浮窗");
            confirmCurrentAppLeft("离开 APP 且无过渡动画", true);
            setSuspendedForSystemUi(false);
            return;
        }

        // 离开目标 APP：先把悬浮窗降级为暖态（保留 Window 资源、透明且不可触摸），
        // 保留目标包名并进入暂停检测阶段；用后续复核抑制过渡动画期间的误触发闪现，
        // 复核期及 PACKAGE_TRANSITION_WINDOW_REUSE_MS 内返回目标 APP 可直接复用暖窗口。
        pendingPackageTransition = new PendingPackageTransition(currentActiveApp);
        confirmCurrentAppLeftKeepingWarmWindow(source + "离开目标 APP，保留窗口资源以便复用");
        setSuspendedForSystemUi(false);

        schedulePackageTransitionStep(
                Const.PACKAGE_TRANSITION_CHECK_DELAY_MS,
                this::confirmPackageAfterTransitionDelay
        );
        Log.d(TAG, source + "离开目标 APP 已将悬浮窗降级为暖态保留；"
                + Const.PACKAGE_TRANSITION_CHECK_DELAY_MS + "ms 后复核包名");
    }


    private void confirmPackageAfterTransitionDelay() {
        PendingPackageTransition transition = pendingPackageTransition;
        if (transition == null) {
            return;
        }

        String confirmedPackage = windowInspector.getActiveRootPackage();

        PackageTransitionDecision.Action action = PackageTransitionDecision.decide(
                transition.targetApp.getPackageName(),
                confirmedPackage
        );
        if (action == PackageTransitionDecision.Action.PAUSE_AND_RECHECK) {
            long pauseDuration = PackageTransitionTiming.getEarlyReturnPauseDuration();
            schedulePackageTransitionStep(pauseDuration, this::resumeAfterEarlyReturnPause);
            Log.d(TAG, "300ms 复核已重回目标 APP，继续暂停检测 "
                    + pauseDuration + "ms 后再恢复，避免误触发闪现");
            return;
        }

        cancelPackageTransition();
        Log.d(TAG, "300ms 复核为非目标包名: " + AccessibilityWindowInspector.packageNameForLog(confirmedPackage)
                + "，恢复检测");
        resumeDetectionForPackage(confirmedPackage);
    }

    private void resumeAfterEarlyReturnPause() {
        if (pendingPackageTransition == null) {
            return;
        }

        String confirmedPackage = windowInspector.getActiveRootPackage();
        cancelPackageTransition();
        Log.d(TAG, "暂停检测结束，复核当前包名: " + AccessibilityWindowInspector.packageNameForLog(confirmedPackage)
                + "，恢复检测");
        resumeDetectionForPackage(confirmedPackage);
    }

    /**
     * 暂停检测阶段结束后，按当前包名恢复常规检测；悬浮窗此前已隐藏，
     * 若当前仍在目标 APP，applyConfirmedPackage 会重新显示悬浮窗并检测页面。
     */
    private void resumeDetectionForPackage(String packageName) {
        if (packageName.isEmpty()) {
            return;
        }
        applyConfirmedPackage(packageName, "暂停检测结束恢复");
        setSuspendedForSystemUi(false);
    }

    public void startFloatingShowPackageDetectionDebounce() {
        packageDetectPauseUtil = SystemClock.elapsedRealtime()
                + Const.FLOATING_SHOW_PACKAGE_DETECTION_DEBOUNCE_MS;

        if (floatingShowPackageDetectionResumeRunnable != null) {
            handler.removeCallbacks(floatingShowPackageDetectionResumeRunnable);
        }
        floatingShowPackageDetectionResumeRunnable =
                this::finishFloatingShowPackageDetectionDebounce;
        handler.postDelayed(
                floatingShowPackageDetectionResumeRunnable,
                Const.FLOATING_SHOW_PACKAGE_DETECTION_DEBOUNCE_MS
        );
        Log.d(TAG, "悬浮窗由无/隐藏变为显示，暂停检测包名变化 "
                + Const.FLOATING_SHOW_PACKAGE_DETECTION_DEBOUNCE_MS + "ms");
    }

    /**
     * 当前 APP 的休闲解禁正式开始后，清理它已经排队的页面检测任务。
     */
    public void pauseDetectionForLeisureTime(CustomApp app) {
        cancelPendingContentCheck();
        cancelPendingPackageConfirmation();
        cancelPackageTransition();
        Log.d(TAG, "APP " + app.getAppName() + " 的休闲解禁已开始，暂停该 APP 页面检测");
    }

    private void finishFloatingShowPackageDetectionDebounce() {
        long remaining = packageDetectPauseUtil - SystemClock.elapsedRealtime();
        if (remaining > 0) {
            handler.postDelayed(floatingShowPackageDetectionResumeRunnable, remaining);
            return;
        }

        packageDetectPauseUtil = 0;
        floatingShowPackageDetectionResumeRunnable = null;
        Log.d(TAG, "悬浮窗显示防抖结束，主动复核当前包名");

        String confirmedPackage = windowInspector.getActiveRootPackage();
        if (confirmedPackage.isEmpty()) {
            Log.d(TAG, "悬浮窗显示防抖结束时包名不明确，等待后续事件或轮询复核");
            return;
        }

        handleObservedPackage(confirmedPackage, "悬浮窗显示防抖结束");
    }


    private void schedulePackageTransitionStep(long delayMillis, Runnable step) {
        long generation = packageTransitionGeneration;
        pendingPackageTransitionStep = () -> {
            if (generation != packageTransitionGeneration) {
                return;
            }
            pendingPackageTransitionStep = null;
            step.run();
        };
        handler.postDelayed(pendingPackageTransitionStep, Math.max(0L, delayMillis));
    }

    private void cancelPackageTransition() {
        packageTransitionGeneration++;
        if (pendingPackageTransitionStep != null) {
            handler.removeCallbacks(pendingPackageTransitionStep);
            pendingPackageTransitionStep = null;
        }
        pendingPackageTransition = null;
    }

    /**
     * 第一次观察到待确认包名时启动一次确认；后续同类事件不会延长等待时间。
     */
    private void schedulePackageConfirmation(String source, long delayMillis) {
        if (pendingPackageConfirmation != null || suspendedForSystemUi) {
            return;
        }

        CustomApp expectedApp = currentActiveApp;
        long generation = ++packageConfirmationGeneration;
        pendingPackageConfirmation = () -> {
            if (generation != packageConfirmationGeneration) {
                return;
            }
            pendingPackageConfirmation = null;
            if (!isSameApp(currentActiveApp, expectedApp) || currentActiveApp == null) {
                return;
            }

            String confirmedPackage = windowInspector.getActiveRootPackage();
            if (confirmedPackage.isEmpty()
                    || confirmedPackage.equals(service.getPackageName())
                    || FloatHelper.isInputMethodApp(confirmedPackage)) {
                Log.d(TAG, "延迟确认时包名不明确，保持遮罩并稍后重试");
                schedulePackageConfirmation("包名不明确重试", UNKNOWN_PACKAGE_RETRY_DELAY_MS);
                return;
            }

            if (expectedApp.getPackageName().equals(confirmedPackage)) {
                Log.d(TAG, "在确认期限内回到目标 APP，保持悬浮窗");
                setSuspendedForSystemUi(false);
            } else if (SYSTEM_UI_PACKAGE.equals(confirmedPackage)) {
                Log.d(TAG, "SystemUI 持续超过设定阈值，临时暂停悬浮窗");
                setSuspendedForSystemUi(true);
            } else {
                Log.d(TAG, "延迟确认后进入其他包名: " + confirmedPackage);
                applyConfirmedPackage(confirmedPackage, "包名延迟确认");
                setSuspendedForSystemUi(false);
            }
        };

        handler.postDelayed(pendingPackageConfirmation, delayMillis);
        Log.d(TAG, source + "观察到待确认包名，" + delayMillis + "ms 后确认，期间保持悬浮窗");
    }

    private void cancelPendingPackageConfirmation() {
        packageConfirmationGeneration++;
        if (pendingPackageConfirmation != null) {
            handler.removeCallbacks(pendingPackageConfirmation);
            pendingPackageConfirmation = null;
        }
    }

    private void applyConfirmedPackage(String packageName, String source) {
        CustomApp detectedApp = detectSupportedApp(packageName);
        if (detectedApp != null) {
            if (!isSameApp(detectedApp, currentActiveApp)) {
                boolean enteringWechat = CustomAppManager.WECHAT_PACKAGE.equals(packageName);
                if (isAppStillInHidePeriod(detectedApp)) {
                    // 目标 APP 仍处于解禁/休闲有效期内：彻底清理前一个 APP 残留的悬浮窗（含 SystemUI 暂停态）
                    if (enteringWechat) {
                        clearWechatBlockDelay();
                    }
                    if (currentActiveApp != null) {
                        confirmCurrentAppLeft(source, true);
                    } else if (listener != null) {
                        listener.onAppLeft(detectedApp);
                    }
                    cancelPendingContentCheck();
                    lastDetectionNotTarget.remove(detectedApp.getPackageName());
                    currentActiveApp = detectedApp;
                    Share.currentApp = currentActiveApp;
                    syncUnlockTimer(detectedApp);
                    setSuspendedForSystemUi(false);
                    syncWindowLeisureAccumulation("enter_unlocked_app");
                    Log.d(TAG, source + "进入已解禁 APP: " + detectedApp.getAppName() + "，继续等待解禁结束");
                    return;
                }

                if (enteringWechat && appSettingsManager.isWechatBlockDelayEnabled()) {
                    // 仅当真实前台已切到微信时才推进延迟屏蔽状态，防止后台事件误延长 2 分钟宽限期
                    if (!packageName.equals(windowInspector.getActiveRootPackage(true))) {
                        scheduleBackgroundWindowEventRecheck();
                        return;
                    }
                    if (currentActiveApp != null) {
                        confirmCurrentAppLeft(source, true);
                    }
                    setSuspendedForSystemUi(false);
                    cancelPendingContentCheck();
                    currentActiveApp = detectedApp;
                    Share.currentApp = currentActiveApp;
                    Log.d(TAG, source + "确认进入微信（延迟屏蔽模式）");
                    scheduleWechatBlockCheck(detectedApp);
                    return;
                }

                if (enteringWechat) {
                    clearWechatBlockDelay();
                }

                if (currentActiveApp != null) {
                    confirmCurrentAppLeft(source, true);
                }
                setSuspendedForSystemUi(false);

                cancelPendingContentCheck();
                currentActiveApp = detectedApp;
                Share.currentApp = currentActiveApp;
                syncWindowLeisureAccumulation("enter_locked_app");
                Log.d(TAG, source + "确认进入 APP: " + detectedApp.getAppName());
                boolean shouldDetectBeforeShow = detectBeforeShowOnNextEntry.getOrDefault(
                        detectedApp.getPackageName(), false);
                lastDetectionNotTarget.remove(detectedApp.getPackageName());
                boolean shouldShowBeforeContentCheck = !shouldDetectBeforeShow
                        && !suspendedForSystemUi
                        && !isAppStillInHidePeriod(detectedApp);
                if (shouldDetectBeforeShow) {
                    Log.d(TAG, "上次离开 " + detectedApp.getAppName()
                            + " 时页面未检测到目标关键词，本次先检测页面文字，再决定是否显示悬浮窗");
                    checkTextContentOptimized(false, "entry_detect_before_show");
                } else if (shouldShowBeforeContentCheck && listener != null) {
                    long firstCheckDelayMs = getFirstContentCheckDelayMs(detectedApp);
                    Log.d(TAG, "确认进入目标 " + detectedApp.getAppName()
                            + "，先显示悬浮窗，" + firstCheckDelayMs + "ms 后检测页面文字");
                    listener.onTargetPackageEnteredBeforeContentCheck(detectedApp);
                    // 悬浮窗刚 addView，真正绘制排在下一次 vsync 的帧回调里；而文本检测会
                    // 阻塞主线程数秒。0 延迟的 handler.post 会在下一帧回调之前就被取出执行，
                    // 把首帧绘制一起卡住，导致悬浮窗“已显示成功”但要 1 秒后才真正渲染。
                    // 因此延后一小段（跨过首帧）再跑阻塞式检测，先让主线程把悬浮窗画出来。
                    handler.postDelayed(
                            () -> checkTextContentOptimized(false, "entry_show_before_check"),
                            firstCheckDelayMs);
                } else {
                    checkTextContentOptimized(false, "entry_direct_check");
                }
            } else if (listener == null || !listener.isChallengeActive()) {
                currentActiveApp = detectedApp;
                Share.currentApp = currentActiveApp;
                if (stillInHidePeriod()) {
                    ensureUnlockTimerScheduled(currentActiveApp);
                } else {
                    requestContentCheck(source + "_same_target_package");
                }
                syncWindowLeisureAccumulation("same_target_package");
            }
            return;
        }

        if (currentActiveApp == null) {
            syncWindowLeisureAccumulation("non_target_package");
            return;
        }

        confirmCurrentAppLeft(source, true);
    }

    private long getFirstContentCheckDelayMs(CustomApp app) {
        if (CustomAppManager.DOUYIN_PACKAGE.equals(app.getPackageName())) {
            return appSettingsManager.getDouyinFirstTextCheckDelayMs();
        }
        return Const.SHOW_BEFORE_CONTENT_CHECK_DELAY_MS;
    }

    private void scheduleWechatBlockCheck(CustomApp wechatApp) {
        // elapsedRealtime 计入设备休眠，熄屏或离开微信超过 2 分钟后不再沿用原计时。
        long now = SystemClock.elapsedRealtime();
        if (wechatBlockDueAtMs == 0 || now > wechatBlockResumeUntilMs) {
            long delaySeconds = appSettingsManager.isWechatBlockDelayEnabled()
                    ? appSettingsManager.getWechatBlockDelaySeconds() : 0;
            wechatBlockDueAtMs = now + delaySeconds * 1000L;
        }
        wechatBlockResumeUntilMs = 0;
        long remainingMs = Math.max(0L, wechatBlockDueAtMs - now);
        handler.removeCallbacks(wechatBlockCheck);
        if (remainingMs > 0) {
            if (listener != null) {
                listener.onAppLeft(wechatApp);
            }
            handler.postDelayed(wechatBlockCheck, remainingMs);
            Log.d(TAG, "微信延迟屏蔽计时中，剩余 " + remainingMs + "ms 后触发弹窗");
        } else {
            checkTextContentOptimized(false, "wechat_delay_due_on_entry");
        }
    }

    // 微信尚未挂载悬浮窗期间，本应用界面也属于离开微信。
    private boolean isUncoveredWechat() {
        return currentActiveApp != null
                && CustomAppManager.WECHAT_PACKAGE.equals(currentActiveApp.getPackageName())
                && !Share.isFloatingWindowVisible;
    }

    private boolean canShowWechatBlock() {
        if (appSettingsManager.isWechatBlockDelayEnabled()
                && SystemClock.elapsedRealtime() < wechatBlockDueAtMs) {
            return false;
        }
        if (isUncoveredWechat()) {
            String foregroundPackage = windowInspector.getActiveRootPackage(true);
            if (foregroundPackage.isEmpty()) {
                handler.removeCallbacks(wechatBlockCheck);
                handler.postDelayed(wechatBlockCheck, UNKNOWN_PACKAGE_RETRY_DELAY_MS);
                return false;
            }
            if (!CustomAppManager.WECHAT_PACKAGE.equals(foregroundPackage)) {
                handleObservedPackage(foregroundPackage, "微信延迟屏蔽复核");
                return false;
            }
            if (detectSupportedApp(foregroundPackage) == null) {
                confirmCurrentAppLeft("微信监测已关闭或已锁屏", true);
                return false;
            }
        }
        handler.removeCallbacks(wechatBlockCheck);
        if (appSettingsManager.isWechatBlockDelayEnabled() && wechatBlockDueAtMs == 0) {
            // 解禁定时到期在微信内直接触发弹窗时，记录到期时间，防止未解锁直接切出又立刻切回重置延迟
            wechatBlockDueAtMs = SystemClock.elapsedRealtime();
        }
        return true;
    }

    private void retainWechatBlockDelay() {
        if (wechatBlockDueAtMs != 0) {
            handler.removeCallbacks(wechatBlockCheck);
            wechatBlockResumeUntilMs =
                    SystemClock.elapsedRealtime() + Const.WECHAT_BLOCK_REENTRY_GRACE_MS;
        }
    }

    private void clearWechatBlockDelay() {
        handler.removeCallbacks(wechatBlockCheck);
        wechatBlockDueAtMs = 0;
        wechatBlockResumeUntilMs = 0;
    }

    // 微信尚未挂载悬浮窗期间，或受控 APP 处于已解禁无遮罩期间，本应用界面也属于离开目标 APP。
    private boolean shouldObserveOwnAppAsLeave() {
        return isUncoveredWechat()
                || (currentActiveApp != null
                        && !Share.isFloatingWindowVisible
                        && isAppStillInHidePeriod(currentActiveApp));
    }

    /**
     * 用户切回本应用（如查看免答题进度）时立即结束当前无遮罩受控 APP 的前台会话，
     * 并切入离开减速（剩余可用时长 / 剩余窗口时长）倒计时。
     */
    public void onOwnAppResumed() {
        if (currentActiveApp != null && !Share.isFloatingWindowVisible) {
            confirmCurrentAppLeft("进入本应用", true);
            setSuspendedForSystemUi(false);
        } else {
            syncWindowLeisureAccumulation("own_app_resumed");
        }
    }

    /**
     * 同步「窗口累计」免答题的扣减态与单一到期恢复定时器：
     * 「防沉迷生效时段 + 亮屏已解锁 + 前台处于已点关悬浮窗的受控 APP」时按原速（1x）扣减，
     * 离开期间按「剩余可用时长 / 剩余窗口时长」减速倒计时。
     */
    public void syncWindowLeisureAccumulation(String reason) {
        if (autoShowHandler != null) {
            autoShowHandler.removeCallbacks(windowLeisureExpiryRunnable);
        }
        if (leisureTimeManager == null) {
            return;
        }
        if (!leisureTimeManager.isRelaxedWindowAccumulatedActive()) {
            leisureTimeManager.setWindowLeisureAccumulating(false);
            return;
        }
        boolean shouldAccumulate = isScheduleActiveNow()
                && isDeviceInteractiveAndUnlocked()
                && currentActiveApp != null
                && !Share.isFloatingWindowVisible
                && relaxManager.shouldMonitorApp(currentActiveApp.getPackageName())
                && leisureTimeManager.isAppUnlockedByWindowLeisure(
                        currentActiveApp.getPackageName());
        leisureTimeManager.setWindowLeisureAccumulating(shouldAccumulate);
        if (autoShowHandler == null) {
            return;
        }
        if (shouldAccumulate) {
            long expiryDelayMs = leisureTimeManager.getRelaxedWindowExpiryDelayMillis();
            if (expiryDelayMs > 0L) {
                autoShowHandler.postDelayed(windowLeisureExpiryRunnable, expiryDelayMs + 50L);
                Log.d(TAG, "窗口累计计时中(" + reason + ")，APP=" + currentActiveApp.getAppName()
                        + "，剩余 " + expiryDelayMs + "ms");
            }
        } else if (isDeviceInteractive()) {
            long expiryDelayMs = leisureTimeManager.getRelaxedWindowExpiryDelayMillis();
            if (expiryDelayMs > 0L) {
                autoShowHandler.postDelayed(windowLeisureExpiryRunnable, expiryDelayMs + 50L);
            }
        }
    }

    private void handleWindowLeisureExpiry() {
        if (leisureTimeManager == null) {
            return;
        }
        long remainingMs = leisureTimeManager.getLeisureTimeRemainingMillis(
                LeisureTimeManager.LeisureMode.RELAXED);
        if (remainingMs > 0L) {
            long expiryDelayMs = leisureTimeManager.getRelaxedWindowExpiryDelayMillis();
            if (autoShowHandler != null && expiryDelayMs > 0L) {
                autoShowHandler.postDelayed(windowLeisureExpiryRunnable, expiryDelayMs + 50L);
            }
            return;
        }
        leisureTimeManager.setWindowLeisureAccumulating(false);
        for (CustomApp app : CustomAppManager.getInstance().getAllApps()) {
            if (app == null || app.getPackageName() == null) {
                continue;
            }
            if (relaxManager.getRecordedRemainingTime(app) <= 0L) {
                Share.setAppManuallyHidden(app, false);
            }
        }
        FloatService.notifyLeisureTimeChanged();
        if (currentActiveApp != null && !isAppStillInHidePeriod(currentActiveApp)) {
            Log.d(TAG, "窗口累计免答题已到期，恢复检测 APP=" + currentActiveApp.getAppName());
            checkTextContentOptimized(true);
        }
    }

    public void onScreenOff() {
        pauseAppStatePolling();
        if (handler != null) {
            handler.removeCallbacks(scheduleBoundaryRunnable);
        }
        if (currentActiveApp != null
                && CustomAppManager.WECHAT_PACKAGE.equals(currentActiveApp.getPackageName())) {
            confirmCurrentAppLeft("熄屏", true);
        }
        syncWindowLeisureAccumulation("screen_off");
    }

    public void onScreenOn() {
        syncScheduleStateAndBoundaryTimer("screen_on", false);
        if (isScheduleActiveNow() && isDeviceInteractiveAndUnlocked()) {
            checkCurrentAppState();
        }
        syncWindowLeisureAccumulation("screen_on");
    }

    public void onUserPresent() {
        syncScheduleStateAndBoundaryTimer("user_present", false);
        if (!isScheduleActiveNow()) {
            syncWindowLeisureAccumulation("user_present_inactive");
            return;
        }
        if (currentActiveApp != null) {
            if (isAppStillInHidePeriod(currentActiveApp)) {
                syncUnlockTimer(currentActiveApp);
                syncWindowLeisureAccumulation("user_present_unlocked");
                Log.d(TAG, "用户解锁后APP仍在解禁期内，已重新校准定时器: " + currentActiveApp.getAppName());
                return;
            }
            Log.d(TAG, "用户解锁后重新检测APP: " + currentActiveApp.getAppName());
            checkTextContentOptimized();
            syncWindowLeisureAccumulation("user_present_locked");
            return;
        }
        String activePackage = windowInspector.getActiveRootPackage();
        if (!activePackage.isEmpty()) {
            handleObservedPackage(activePackage, "用户解锁");
        }
        syncWindowLeisureAccumulation("user_present");
    }

    public void onAppUnlocked(CustomApp app) {
        if (app != null && CustomAppManager.WECHAT_PACKAGE.equals(app.getPackageName())) {
            clearWechatBlockDelay();
        }
    }

    public void onWechatBlockDelayChanged() {
        clearWechatBlockDelay();
        if (isUncoveredWechat() && !isAppStillInHidePeriod(currentActiveApp)) {
            if (appSettingsManager.isWechatBlockDelayEnabled()) {
                scheduleWechatBlockCheck(currentActiveApp);
            } else {
                checkTextContentOptimized(false, "wechat_delay_disabled");
            }
        }
    }

    private void confirmCurrentAppLeft(String source, boolean notifyListener) {
        if (currentActiveApp == null) {
            return;
        }

        CustomApp leftApp = currentActiveApp;
        Log.d(TAG, source + "确认离开 APP: " + leftApp.getAppName());
        rememberNextEntryDisplayOrder(leftApp);
        Share.clearAppState(leftApp);
        cancelPendingContentCheck();
        if (CustomAppManager.WECHAT_PACKAGE.equals(leftApp.getPackageName())) {
            retainWechatBlockDelay();
        }
        currentActiveApp = null;
        Share.currentApp = null;
        syncWindowLeisureAccumulation("app_left");
        if (notifyListener && listener != null) {
            listener.onAppLeft(leftApp);
        }
    }

    /**
     * 与 confirmCurrentAppLeft 一致地清理离开状态，但不销毁悬浮窗，而是通知监听方
     * 将其降级为暖态保留，供 300ms 复核期及后续短时返回复用。
     */
    private void confirmCurrentAppLeftKeepingWarmWindow(String source) {
        if (currentActiveApp == null) {
            return;
        }

        CustomApp leftApp = currentActiveApp;
        confirmCurrentAppLeft(source, false);
        if (listener != null) {
            listener.onTargetPackageTransitionLeft(leftApp);
        }
    }

    private void rememberNextEntryDisplayOrder(CustomApp app) {
        boolean shouldDetectBeforeShow = lastDetectionNotTarget.getOrDefault(
                        app.getPackageName(), false)
                && !leisureTimeManager.isAnyLeisureTimeActive()
                && !isAppStillInHidePeriod(app);
        detectBeforeShowOnNextEntry.put(app.getPackageName(), shouldDetectBeforeShow);
        Log.d(TAG, "记录 " + app.getAppName() + " 下次进入策略: "
                + (shouldDetectBeforeShow ? "先检测再决定是否显示" : "按常规抢先显示"));
    }

    private void setSuspendedForSystemUi(boolean suspended) {
        if (suspendedForSystemUi == suspended) {
            return;
        }
        suspendedForSystemUi = suspended;
        if (listener != null) {
            listener.onSystemUiSuspensionChanged(suspended);
        }
    }

    public void cleanup() {
        // 清理所有APP的定时器
        cancelAllUnlockTimers();
        if (autoShowHandler != null) {
            autoShowHandler.removeCallbacks(windowLeisureExpiryRunnable);
        }
        if (leisureTimeManager != null) {
            leisureTimeManager.setWindowLeisureAccumulating(false);
        }
        
        // 清理应用状态检测Handler
        pauseAppStatePolling();
        
        // 清理内容检测Handler
        cancelPendingContentCheck();
        clearWechatBlockDelay();
        cancelPendingPackageConfirmation();
        cancelPackageTransition();
        cancelBackgroundWindowEventRecheck();
        if (handler != null) {
            handler.removeCallbacks(scheduleBoundaryRunnable);
        }
        packageDetectPauseUtil = 0;
        if (floatingShowPackageDetectionResumeRunnable != null) {
            handler.removeCallbacks(floatingShowPackageDetectionResumeRunnable);
            floatingShowPackageDetectionResumeRunnable = null;
        }
        lastDetectionNotTarget.clear();
        detectBeforeShowOnNextEntry.clear();
    }

    /**
     * 检测包名对应的支持APP（统一使用CustomApp）
     */
    private CustomApp detectSupportedApp(String packageName) {
        if (CustomAppManager.WECHAT_PACKAGE.equals(packageName)
                && !isDeviceInteractiveAndUnlocked()) {
            return null;
        }
        return CustomAppManager.getInstance().detectSupportedApp(packageName, relaxManager);
    }

    private boolean isDeviceInteractiveAndUnlocked() {
        PowerManager powerManager = service.getSystemService(PowerManager.class);
        if (powerManager != null && !powerManager.isInteractive()) {
            return false;
        }
        KeyguardManager keyguardManager = service.getSystemService(KeyguardManager.class);
        return keyguardManager == null || !keyguardManager.isKeyguardLocked();
    }

    private boolean isDetectionPaused() {
        // 休闲期间悬浮窗照常展示，仅点关闭时免答题；因此不因休闲暂停页面检测。
        return isPackageTransitionDetectionPaused();
    }

    private boolean isPackageTransitionDetectionPaused() {
        return pendingPackageTransition != null;
    }

    private boolean isPackageDetectPaused() {
        return SystemClock.elapsedRealtime() < packageDetectPauseUtil;
    }
}
