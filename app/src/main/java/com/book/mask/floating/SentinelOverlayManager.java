package com.book.mask.floating;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import com.book.mask.lifecycle.PowerSaveModeDetector;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.ui.PermissionStatus;

/**
 * 1×1 防冻结哨兵悬浮窗管理器。
 * <p>
 * 完全独立于业务遮罩 {@link FloatingWindowManager}，绝不触碰
 * {@code Share.isFloatingWindowVisible} 与暖窗口复核状态机。
 * 通过在屏幕左上角挂载 1×1 像素、已真实提交帧的可见 {@code TYPE_APPLICATION_OVERLAY} 窗口，
 * 避免国产 ROM 省电模式在用户离开目标应用后将本进程打入 cgroup 冻结。
 */
public class SentinelOverlayManager {

    private static final String TAG = "SentinelOverlay";
    private static final int SENTINEL_BG_COLOR = 0x02000000;
    private static final float SENTINEL_WINDOW_ALPHA = 0.1f;

    private final Context windowContext;
    private final WindowManager windowManager;
    private final AppSettingsManager appSettingsManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private SentinelView sentinelView;
    private boolean screenInteractive = true;
    private boolean destroyed = false;

    public SentinelOverlayManager(Context windowContext,
                                  WindowManager windowManager,
                                  AppSettingsManager appSettingsManager) {
        this.windowContext = windowContext;
        this.windowManager = windowManager;
        this.appSettingsManager = appSettingsManager;
    }

    /**
     * 服务连接后启动哨兵评估。
     */
    public void start() {
        destroyed = false;
        screenInteractive = queryDeviceInteractive();
        evaluateOnMainThread("service_start");
    }

    /**
     * 亮屏/息屏状态变化时更新挂载状态（息屏必定卸载）。
     */
    public void onScreenInteractiveChanged(boolean interactive) {
        runOnMainThread(() -> {
            if (destroyed) {
                return;
            }
            screenInteractive = interactive;
            evaluateAndApply(interactive ? "screen_on" : "screen_off");
        });
    }

    /**
     * 重新读取交互态、省电模式及配置并应用挂载状态。
     */
    public void refresh(String reason) {
        runOnMainThread(() -> {
            if (destroyed) {
                return;
            }
            screenInteractive = queryDeviceInteractive();
            evaluateAndApply(reason);
        });
    }

    public boolean isMounted() {
        return sentinelView != null;
    }

    public void destroy() {
        destroyed = true;
        mainHandler.removeCallbacksAndMessages(null);
        if (Looper.myLooper() == Looper.getMainLooper()) {
            unmount("service_destroy");
        } else {
            mainHandler.post(() -> unmount("service_destroy"));
        }
    }

    /**
     * 识别事件是否来自本类的哨兵窗口 View，供无障碍窗口检测直接忽略。
     */
    static boolean isSentinelWindowClass(CharSequence className) {
        return className != null && SentinelView.class.getName().contentEquals(className);
    }

    private void evaluateOnMainThread(String reason) {
        runOnMainThread(() -> {
            if (destroyed) {
                return;
            }
            evaluateAndApply(reason);
        });
    }

    private void runOnMainThread(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            mainHandler.post(action);
        }
    }

    private void evaluateAndApply(String reason) {
        if (shouldMount()) {
            mount(reason);
        } else {
            unmount(reason);
        }
    }

    private boolean shouldMount() {
        if (destroyed || windowManager == null || windowContext == null || !screenInteractive) {
            return false;
        }
        if (!PermissionStatus.canDrawOverlays(windowContext)) {
            return false;
        }
        int mode = appSettingsManager.getSentinelWindowMode();
        if (mode == AppSettingsManager.SENTINEL_MODE_DISABLED) {
            return false;
        }
        if (mode == AppSettingsManager.SENTINEL_MODE_ALWAYS_SCREEN_ON) {
            return true;
        }
        return PowerSaveModeDetector.isPowerSaveMode(windowContext);
    }

    private boolean queryDeviceInteractive() {
        if (windowContext == null) {
            return true;
        }
        try {
            PowerManager powerManager = windowContext.getSystemService(PowerManager.class);
            return powerManager == null || powerManager.isInteractive();
        } catch (Throwable e) {
            return true;
        }
    }

    private void mount(String reason) {
        if (sentinelView != null || windowManager == null || windowContext == null) {
            return;
        }
        SentinelView view = new SentinelView(windowContext);
        WindowManager.LayoutParams params = buildLayoutParams();
        try {
            windowManager.addView(view, params);
            sentinelView = view;
            Log.d(TAG, "哨兵悬浮窗已挂载, 原因=" + reason);
        } catch (Exception e) {
            sentinelView = null;
            Log.w(TAG, "挂载哨兵悬浮窗失败, 原因=" + reason, e);
        }
    }

    private void unmount(String reason) {
        if (sentinelView == null) {
            return;
        }
        SentinelView viewToRemove = sentinelView;
        sentinelView = null;
        if (windowManager == null) {
            return;
        }
        try {
            windowManager.removeView(viewToRemove);
            Log.d(TAG, "哨兵悬浮窗已卸载, 原因=" + reason);
        } catch (Exception e) {
            Log.w(TAG, "卸载哨兵悬浮窗出错, 原因=" + reason, e);
        }
    }

    private static WindowManager.LayoutParams buildLayoutParams() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams();
        params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        params.width = 1;
        params.height = 1;
        params.x = 0;
        params.y = 0;
        params.gravity = Gravity.LEFT | Gravity.TOP;
        params.format = PixelFormat.TRANSLUCENT;
        // 避免设为 0f 被部分 ROM WMS 判为不可见窗口；同时 < 0.8f 满足 Android 12+ Untrusted Touch 豁免
        params.alpha = SENTINEL_WINDOW_ALPHA;
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        params.setTitle("MaskSentinelOverlay");
        return params;
    }

    /**
     * 专用于哨兵悬浮窗的隔离 View：具备极微弱非零底色以提交真实 Surface 帧，同时屏蔽自身无障碍事件。
     */
    static final class SentinelView extends View {
        SentinelView(Context context) {
            super(context);
            setBackgroundColor(SENTINEL_BG_COLOR);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }

        @Override
        public void sendAccessibilityEvent(int eventType) {
            // 不向无障碍系统派发自身窗口事件，避免干扰前台识别
        }

        @Override
        public void sendAccessibilityEventUnchecked(AccessibilityEvent event) {
            // 不向无障碍系统派发自身窗口事件
        }

        @Override
        public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) {
            return false;
        }
    }
}
