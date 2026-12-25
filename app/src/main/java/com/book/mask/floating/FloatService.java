package com.book.mask.floating;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import com.book.mask.R;

import com.book.mask.constant.Const;
import com.book.mask.config.CustomAppManager;
import com.book.mask.config.InputMethodPackageManager;
import com.book.mask.config.Share;
import com.book.mask.lifecycle.ServiceKeepAliveManager;
import com.book.mask.personalize.RelaxManager;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.personalize.LeisureTimeManager;
import com.book.mask.config.CustomApp;
import com.book.mask.network.DeviceInfoReporter;
import com.book.mask.network.TextFetcher;
import com.book.mask.ui.AppThemeManager;
import com.book.mask.ui.DialogAutoDismissController;
import com.book.mask.util.DateUtils;

/**
 * 悬浮窗无障碍服务
 * 协调各个管理器，提供核心服务功能
 */
public class FloatService extends AccessibilityService
{
    private static final String TAG = "FloatingAccessibility";
    private static FloatService instance;


    // 核心管理器
    private FloatingWindowManager floatingWindowManager;
    private AppStateManager appStateManager;
    
    // 保活管理器与哨兵悬浮窗管理器
    private ServiceKeepAliveManager keepAliveManager;
    private SentinelOverlayManager sentinelOverlayManager;
    
    // 设置管理器
    private RelaxManager relaxManager;
    private AppSettingsManager appSettingsManager;
    private LeisureTimeManager leisureTimeManager;
    
    // 设备信息上报器
    private DeviceInfoReporter deviceInfoReporter;
    
    // 悬浮窗文字获取器
    private TextFetcher textFetcher;

    // 悬浮窗管理相关
    private Context overlayWindowContext;
    private WindowManager windowManager;
    private Handler handler;
    private long challengeStartElapsedMs = 0L;

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.d(TAG, "AccessibilityService 已连接！");

        Log.d(TAG, "AccessibilityService 开始连接");
        
        // 初始化处理器
        handler = new Handler(Looper.getMainLooper());

        // 初始化独立于无障碍服务 Token 的 TYPE_APPLICATION_OVERLAY 窗口上下文与 WindowManager
        overlayWindowContext = createOverlayWindowContext();
        windowManager = (WindowManager) overlayWindowContext.getSystemService(WINDOW_SERVICE);
        
        // 增量更新无障碍服务配置，保留 XML 中的 description / canRetrieveWindowContent / settingsActivity 等属性
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) {
            info = new AccessibilityServiceInfo();
        }
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.flags |= AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        setServiceInfo(info);
        
        // 预注册当前已启用的输入法与默认输入法，避免键盘弹出时误判为离开目标 APP
        InputMethodPackageManager.getInstance().registerEnabledInputMethods(this);

        // 初始化设置管理器
        relaxManager = new RelaxManager(this);
        appSettingsManager = new AppSettingsManager(this);
        leisureTimeManager = new LeisureTimeManager(this);
        
        // 初始化设备信息上报器并上报设备信息
        deviceInfoReporter = new DeviceInfoReporter(this);
        deviceInfoReporter.reportDeviceInfo();
        
        // 初始化悬浮窗文字获取器
        textFetcher = new TextFetcher(this);
        
        // 初始化核心管理器
        initManagers();

        // 初始化防冻结哨兵悬浮窗管理器
        sentinelOverlayManager = new SentinelOverlayManager(
                overlayWindowContext, windowManager, appSettingsManager);
        sentinelOverlayManager.start();
        
        // 初始化保活管理器
        try {
            Log.d(TAG, "开始初始化保活管理器");
            initKeepAliveManager();
            Log.d(TAG, "保活管理器初始化完成");
        } catch (Exception e) {
            Log.e(TAG, "保活管理器初始化失败", e);
        }
        
        Log.d(TAG, "AccessibilityService 配置完成");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        DialogAutoDismissController.checkOverdueIfAny();
        if (appStateManager != null) {
            appStateManager.handleAccessibilityEvent(event);
        }
    }

    /**
     * 记录答题验证开始时间
     */
    public void onChallengeStart() {
        Share.challengeStartTime = System.currentTimeMillis();
        challengeStartElapsedMs = SystemClock.elapsedRealtime();
        Log.d(TAG, "答题验证开始，暂停应用状态检测 [时间: " + DateUtils.formatTime(Share.challengeStartTime) + "]");
    }

    /**
     * 重置答题验证时间
     */
    public void onChallengeEnd() {
        long endTime = System.currentTimeMillis();
        long endElapsedMs = SystemClock.elapsedRealtime();
        long duration = challengeStartElapsedMs > 0L
                ? Math.max(0L, endElapsedMs - challengeStartElapsedMs)
                : 0L;
        Log.d(TAG, "答题验证结束，恢复应用状态检测 [开始: " + DateUtils.formatTime(Share.challengeStartTime)
                + ", 结束: " + DateUtils.formatTime(endTime) + ", 用时: " + duration + "ms]");
        Share.challengeStartTime = 0;
        challengeStartElapsedMs = 0L;
    }

    /**
     * 初始化核心管理器
     */
    private void initManagers() {
        // 初始化应用状态管理器
        appStateManager = new AppStateManager(this, relaxManager, leisureTimeManager);
        appStateManager.setOnAppStateListener(new AppStateManager.OnAppStateListener() {
            @Override
            public void onAppStateChanged(CustomApp app, boolean isTargetInterface) {
                if (isTargetInterface) {
                    if (floatingWindowManager.isSuspendedForPageTransition()
                            || !floatingWindowManager.isFloatingWindowVisible()) {
                        floatingWindowManager.showFloatingWindow(app);
                    }
                } else {
                    if (floatingWindowManager.isFloatingWindowVisible()) {
                        floatingWindowManager.suspendForPageTransition(app);
                    }
                }
            }

            @Override
            public void onTargetPackageEnteredBeforeContentCheck(CustomApp app) {
                floatingWindowManager.showFloatingWindow(app);
            }
            
            @Override
            public void onAppLeft(CustomApp app) {
                floatingWindowManager.hideFloatingWindow();
            }

            @Override
            public void onTargetPackageTransitionLeft(CustomApp app) {
                floatingWindowManager.suspendForPackageTransition(app);
            }

            @Override
            public void onSystemUiSuspensionChanged(boolean suspended) {
                floatingWindowManager.setSuspendedForSystemUi(suspended);
            }

            @Override
            public void onScheduleInactive() {
                // 非防沉迷时段无条件卸载窗口（含包名切换暖窗口与答题层）
                floatingWindowManager.hideFloatingWindow();
            }
            
            @Override
            public void onTimerTriggered(CustomApp app) {
                // 定时器触发时的处理
            }
            
            @Override
            public boolean isChallengeActive() {
                return floatingWindowManager.getChallengeManager() != null &&
                       floatingWindowManager.getChallengeManager().isChallengeActive();
            }
        });
        
        // 初始化悬浮窗管理器
        floatingWindowManager = new FloatingWindowManager(
                overlayWindowContext, this, windowManager,
                appSettingsManager, leisureTimeManager,
                relaxManager,
                textFetcher, handler);
        floatingWindowManager.setOnFloatingWindowListener(new FloatingWindowManager.OnFloatingWindowListener() {
            @Override
            public void onChallengeCorrect() {
                handleChallengeCorrect();
            }

            @Override
            public void onChallengeCancel() {
                Log.d(TAG, "用户取消答题验证");
            }

            @Override
            public boolean onLeisureTimeCloseRequested(
                    LeisureTimeManager.RelaxedSlot slot) {
                return handleLeisureTimeClose(slot);
            }

            @Override
            public void onFloatingWindowShownFromHidden() {
                appStateManager.startFloatingShowPackageDetectionDebounce();
            }
        });
        
        // 启动应用状态检测增强机制，并从持久化记录恢复未到期解禁状态
        appStateManager.restoreActiveUnlockStates();
        appStateManager.initAppStateEnhancement();
    }
    
    private CustomApp resolveTargetAppForClose() {
        CustomApp app = floatingWindowManager != null
                ? floatingWindowManager.getCurrentWindowApp()
                : null;
        if (app == null) {
            app = Share.currentApp;
        }
        if (app != null && app.getPackageName() != null) {
            CustomApp latest = CustomAppManager.getInstance()
                    .getAppByPackageName(app.getPackageName());
            if (latest != null) {
                return latest;
            }
        }
        return app;
    }

    /**
     * 处理答题验证成功
     */
    private void handleChallengeCorrect() {
        Log.d(TAG, "答题验证成功，关闭悬浮窗");

        CustomApp currentActiveApp = resolveTargetAppForClose();
        if (currentActiveApp != null) {
            closeFloatingWindow(currentActiveApp);
        }
    }

    /**
     * 尝试使用一次休闲时刻免答题关闭悬浮窗。
     *
     * @param slot 宽松版选中的槽位；严格版或免答题已激活时传 null
     */
    private boolean handleLeisureTimeClose(LeisureTimeManager.RelaxedSlot slot) {
        CustomApp currentActiveApp = resolveTargetAppForClose();
        if (currentActiveApp == null) {
            return false;
        }

        LeisureTimeManager.LeisureMode leisureMode =
                leisureTimeManager.activateLeisureTimeForClose(
                        slot, currentActiveApp.getPackageName());
        if (leisureMode == null) {
            leisureMode = leisureTimeManager.getActiveLeisureMode();
            if (leisureMode == null) {
                return false;
            }
        }

        boolean isWindowAccumulated = leisureMode == LeisureTimeManager.LeisureMode.RELAXED
                && leisureTimeManager.getActiveRelaxedDurationMode()
                        == LeisureTimeManager.RelaxedDurationMode.WINDOW_ACCUMULATED;
        if (isWindowAccumulated) {
            leisureTimeManager.recordWindowLeisureAppUnlocked(currentActiveApp.getPackageName());
            long remainingMillis =
                    leisureTimeManager.getLeisureTimeRemainingMillis(leisureMode);
            if (remainingMillis <= 0L) {
                return false;
            }
            int leisureSeconds = (int) Math.min(
                    RelaxManager.MAX_RECORDED_CLOSE_INTERVAL_SECONDS,
                    (remainingMillis + 999L) / 1000L);
            String windowEndText = DateUtils.formatHourMinute(
                    leisureTimeManager.getRelaxedActiveWindowEndMillis());
            Log.d(TAG, "APP " + currentActiveApp.getAppName()
                    + " 已通过窗口累计免答题解锁，可用剩余 "
                    + RelaxManager.getIntervalDisplayText(leisureSeconds)
                    + "，窗口截止 " + windowEndText
                    + "，今日已消耗 "
                    + leisureTimeManager.getLeisureUsedCountToday(leisureMode) + "/"
                    + leisureTimeManager.getLeisureDailyCount(leisureMode) + " 次");
            // 窗口累计会话不写入 RelaxManager 普通墙钟解禁记录，避免暂停/到期后状态错乱
            Share.setAppManuallyHidden(currentActiveApp, true);
            Share.clearAppState(currentActiveApp);
            appStateManager.pauseDetectionForLeisureTime(currentActiveApp);
            floatingWindowManager.hideFloatingWindow();
            appStateManager.onAppUnlocked(currentActiveApp);
            appStateManager.syncWindowLeisureAccumulation("window_leisure_close");
            return true;
        }

        // 首次触发按完整时长计时；全局解禁期间关闭其他 APP 时沿用剩余时间（向上取整到秒，避免早于全局截止时刻约 1 秒到期或末秒落回 0）
        long remainingMillis =
                leisureTimeManager.getLeisureTimeRemainingMillis(leisureMode);
        if (remainingMillis <= 0L) {
            return false;
        }
        int leisureSeconds = (int) Math.min(
                RelaxManager.MAX_RECORDED_CLOSE_INTERVAL_SECONDS,
                (remainingMillis + 999L) / 1000L);
        logInfoOfLeisure(currentActiveApp, leisureMode, leisureSeconds);

        // 休闲时刻不消耗该 APP 的宽松次数
        // 仅在休闲剩余时长不短于该 APP 当前已有解禁剩余时长时覆盖记录，避免缩短原有解禁
        long existingRemainingMs = relaxManager.getRecordedRemainingTime(currentActiveApp);
        long leisureRemainingMs = leisureSeconds * 1000L;
        if (leisureRemainingMs >= existingRemainingMs) {
            relaxManager.recordAppCloseTime(currentActiveApp, leisureSeconds, false);
        }
        // 标为手动隐藏，防止后续检测
        Share.setAppManuallyHidden(currentActiveApp, true);
        Share.clearAppState(currentActiveApp);
        // 取消排队的页面检测任务
        appStateManager.pauseDetectionForLeisureTime(currentActiveApp);

        // 悬浮窗的隐藏、到期恢复定时器
        floatingWindowManager.hideFloatingWindow();
        appStateManager.onAppUnlocked(currentActiveApp);
        appStateManager.startLeisureTimer(
                currentActiveApp, Math.max(leisureRemainingMs, existingRemainingMs));
        return true;
    }

    /**
     * 打印本次休闲解禁获得的时长及今日消耗进度。
     */
    private void logInfoOfLeisure(CustomApp app, LeisureTimeManager.LeisureMode leisureMode, int leisureSeconds) {
        Log.d(TAG, "APP " + app.getAppName()
                + " 已获得 " + RelaxManager.getIntervalDisplayText(leisureSeconds)
                + " 休闲解禁，今日已消耗 "
                + leisureTimeManager.getLeisureUsedCountToday(leisureMode) + "/"
                + leisureTimeManager.getLeisureDailyCount(leisureMode) + " 次");
    }

    private void closeFloatingWindow(CustomApp currentActiveApp) {
        String appName = currentActiveApp.getAppName();
        int intervalSeconds = relaxManager.getAppInterval(currentActiveApp);
        boolean wasRelaxedMode = relaxManager.isLastRelaxedMode(intervalSeconds);
        if (wasRelaxedMode) {
            int currentCount = relaxManager.getAppRelaxedCloseCount(currentActiveApp);
            if (currentCount < relaxManager.getEffectiveRelaxedLimitCount(currentActiveApp)) {
                relaxManager.incrementAppRelaxedCloseCount(currentActiveApp);
                Log.d(TAG, "APP " + appName + " 宽松版关闭。之前次数: " + currentCount
                        + ", 现在次数: " + (currentCount + 1));
            } else {
                // 宽松次数已用完：本次关闭按严格档最长时长计时
                intervalSeconds = RelaxManager.getMaxStrictInterval();
                Log.d(TAG, "APP " + appName + " 宽松次数已用完，强制切回严格版");
            }
            // 宽松版仅单次生效：消费后立即将后续解禁时长切回严格档最长时长
            relaxManager.setAppInterval(
                    currentActiveApp, RelaxManager.getMaxStrictInterval());
        }

        long interval = intervalSeconds * 1000L;
        Log.d(TAG, "APP " + appName + " 本次关闭时长: " + intervalSeconds + "秒");

        relaxManager.recordAppCloseTime(currentActiveApp, intervalSeconds, false);
        Share.setAppManuallyHidden(currentActiveApp, true);
        Share.clearAppState(currentActiveApp);
        if (wasRelaxedMode) {
            notifyHomeFragmentUpdate(currentActiveApp);
        }
        floatingWindowManager.hideFloatingWindow();
        appStateManager.onAppUnlocked(currentActiveApp);
        appStateManager.startTimer(currentActiveApp, interval);

        String intervalText = RelaxManager.getIntervalDisplayText(intervalSeconds);
        Log.d(TAG, "计划在" + intervalText + "后自动重新显示悬浮窗 (APP: " + appName + ")");
    }
    
    /**
     * 初始化保活管理器
     */
    private void initKeepAliveManager() {
        keepAliveManager = new ServiceKeepAliveManager(this);
        keepAliveManager.setOnServiceStateListener(new ServiceKeepAliveManager.OnServiceStateListener() {
            @Override
            public void onScreenOff() {
                // 息屏保留哨兵窗挂载以支持亮屏自动解冻，此处仅触发检测轮询节能暂停
                if (sentinelOverlayManager != null) {
                    sentinelOverlayManager.onScreenInteractiveChanged(false);
                }
                if (appStateManager != null) {
                    appStateManager.onScreenOff();
                }
            }

            @Override
            public void onScreenOn() {
                if (sentinelOverlayManager != null) {
                    sentinelOverlayManager.onScreenInteractiveChanged(true);
                }
                if (appStateManager != null) {
                    appStateManager.onScreenOn();
                }
            }

            @Override
            public void onUserPresent() {
                Log.d(TAG, "用户解锁设备，重新检查应用状态");
                if (sentinelOverlayManager != null) {
                    sentinelOverlayManager.onScreenInteractiveChanged(true);
                }
                if (appStateManager != null) {
                    appStateManager.onUserPresent();
                }
                refreshVisibleFloatingUnlockHint();
            }

            @Override
            public void onPowerSaveModeChanged() {
                AppThemeManager.applyNightMode(FloatService.this);
                if (floatingWindowManager != null) {
                    floatingWindowManager.onThemeChanged();
                }
                if (sentinelOverlayManager != null) {
                    sentinelOverlayManager.refresh("power_save_changed");
                }
            }

            @Override
            public void onSystemTimeChanged() {
                if (appStateManager != null) {
                    appStateManager.onSystemTimeChanged();
                }
                refreshVisibleFloatingUnlockHint();
                if (instance != null) {
                    Intent updateIntent = new Intent(Const.ACTION_UPDATE_RELAXED_COUNT)
                            .setPackage(instance.getPackageName());
                    instance.sendBroadcast(updateIntent);
                }
            }
        });
        
        // 启动保活机制
        keepAliveManager.startKeepAlive();
        
        Log.d(TAG, "保活管理器已初始化");
    }

    private void refreshVisibleFloatingUnlockHint() {
        if (floatingWindowManager != null && floatingWindowManager.isFloatingWindowVisible()) {
            CustomApp windowApp = Share.currentApp != null
                    ? Share.currentApp
                    : floatingWindowManager.getCurrentWindowApp();
            floatingWindowManager.refreshUnlockDurationHint(windowApp);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        AppThemeManager.applyNightMode(this);
        if (floatingWindowManager != null) {
            floatingWindowManager.onThemeChanged();
        }
    }

    @Override
    public void onInterrupt() {
        Log.w(TAG, "AccessibilityService 被中断");
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        instance = null;
        
        // 清理管理器资源
        if (appStateManager != null) {
            appStateManager.cleanup();
        }
        
        if (floatingWindowManager != null) {
            floatingWindowManager.cleanup();
        }
        overlayWindowContext = null;
        
        // 清理保活管理器与哨兵悬浮窗
        if (sentinelOverlayManager != null) {
            sentinelOverlayManager.destroy();
            sentinelOverlayManager = null;
        }
        if (keepAliveManager != null) {
            keepAliveManager.stopKeepAlive();
        }
        
        // 释放设备信息上报器资源
        if (deviceInfoReporter != null) {
            deviceInfoReporter.release();
            deviceInfoReporter = null;
        }
        
        // 清理悬浮窗文字获取器
        if (textFetcher != null) {
            textFetcher.cleanup();
            textFetcher = null;
        }
        
        // 清理多APP状态
        Share.clearAllAppStates();

        Log.d(TAG, "AccessibilityService 已销毁");
    }

    /**
     * 基于 ApplicationContext 创建 TYPE_APPLICATION_OVERLAY (2038) 的 WindowContext，
     * 避免使用 AccessibilityService 自身上下文导致系统将悬浮窗挂入无障碍专用 Token (type=2032)。
     */
    private Context createOverlayWindowContext() {
        Context appContext = getApplicationContext();
        Context baseContext = appContext;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            DisplayManager displayManager = appContext.getSystemService(DisplayManager.class);
            Display defaultDisplay = displayManager != null
                    ? displayManager.getDisplay(Display.DEFAULT_DISPLAY)
                    : null;
            if (defaultDisplay != null) {
                try {
                    baseContext = appContext.createDisplayContext(defaultDisplay)
                            .createWindowContext(
                                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
                } catch (RuntimeException e) {
                    Log.w(TAG, "创建 TYPE_APPLICATION_OVERLAY WindowContext 失败，回退 ApplicationContext", e);
                }
            }
        }
        return new ContextThemeWrapper(baseContext, R.style.Theme_Basic);
    }

    public static boolean isServiceRunning() {
        return instance != null;
    }

    public static void notifySentinelStateRefresh() {
        if (instance != null && instance.sentinelOverlayManager != null) {
            instance.sentinelOverlayManager.refresh("manual_or_config_refresh");
        }
    }

    public static boolean isSentinelWindowMounted() {
        return instance != null
                && instance.sentinelOverlayManager != null
                && instance.sentinelOverlayManager.isMounted();
    }

    /**
     * 重置所有 APP 的悬浮窗/解禁状态：同步清空持久化关闭记录、内存态与恢复定时器。
     */
    public static void resetAllFloatingStates(android.content.Context context) {
        if (context != null) {
            new RelaxManager(context).clearAllAppCloseRecords();
        }
        Share.appManuallyHidden.clear();
        Share.appStates.clear();
        if (instance != null && instance.appStateManager != null) {
            instance.appStateManager.cancelAllUnlockTimers();
        }
    }

    /**
     * 通知时间间隔设置已更新，立即应用新的间隔
     */
    public static void notifyIntervalChanged() {
        if (instance != null && instance.floatingWindowManager != null) {
            CustomApp currentActiveApp = Share.currentApp;
            instance.floatingWindowManager.updateFloatingWindowContent(currentActiveApp);
            
            // 如果当前有正在运行的自动显示定时器，重新启动它
            if (instance.appStateManager != null) {
                // 重新启动定时器逻辑
                Log.d(instance.TAG, "时间间隔设置已更新");
            }
        }
    }

    public static void notifyLeisureTimeChanged() {
        if (instance != null && instance.floatingWindowManager != null) {
            instance.floatingWindowManager.updateFloatingWindowContent(Share.currentApp);
        }
    }

    public static void notifyOwnAppResumed() {
        if (instance != null && instance.appStateManager != null) {
            instance.appStateManager.onOwnAppResumed();
        }
    }

    public static void notifyScheduleChanged() {
        if (instance == null) {
            return;
        }
        if (instance.appStateManager != null) {
            instance.appStateManager.onScheduleConfigChanged();
        }
        if (instance.floatingWindowManager != null) {
            instance.floatingWindowManager.updateFloatingWindowContent(Share.currentApp);
        }
        try {
            Intent intent = new Intent(Const.ACTION_UPDATE_RELAXED_COUNT)
                    .setPackage(instance.getPackageName());
            instance.sendBroadcast(intent);
        } catch (Exception e) {
            Log.w(TAG, "发送时段变更广播失败: " + e.getMessage());
        }
    }

    public static void notifyWechatBlockDelayChanged() {
        if (instance != null && instance.appStateManager != null) {
            instance.appStateManager.onWechatBlockDelayChanged();
        }
    }

    public static void notifyReminderProviderChanged() {
        notifyReminderContentChanged();
    }

    public static void notifyHintSourceChanged() {
        if (instance != null && instance.floatingWindowManager != null) {
            instance.floatingWindowManager.onHintSourceChanged();
        }
    }

    public static void notifyReminderContentChanged() {
        if (instance != null && instance.floatingWindowManager != null) {
            instance.floatingWindowManager.onReminderContentChanged();
        }
    }
    
    /**
     * 通知HomeFragment更新特定APP的UI显示 - 支持自定义APP
     */
    private void notifyHomeFragmentUpdate(CustomApp app) {
        try {
            // 通过广播通知MainActivity更新HomeFragment
            Intent intent = new Intent(Const.ACTION_UPDATE_RELAXED_COUNT)
                    .setPackage(getPackageName());
            String appName = app.getAppName();
            intent.putExtra("app_name", appName);
            sendBroadcast(intent);
            Log.d(TAG, "已发送更新APP " + appName + " 宽松版次数的广播");
        } catch (Exception e) {
            Log.w(TAG, "发送更新广播失败: " + e.getMessage());
        }
    }
}
