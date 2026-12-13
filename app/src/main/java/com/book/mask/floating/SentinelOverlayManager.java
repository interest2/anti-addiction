package com.book.mask.floating;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import com.book.mask.lifecycle.PowerSaveModeDetector;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.ui.PermissionStatus;

/**
 * 防冻结哨兵悬浮窗管理器（约 2dp × 2dp）。
 * <p>
 * 完全独立于业务遮罩 {@link FloatingWindowManager}，绝不触碰
 * {@code Share.isFloatingWindowVisible} 与暖窗口复核状态机。
 * 通过在屏幕左上角挂载严格大于 {@code 1dp × 1dp}（以规避荣耀 iAware {@code AwareProcessWindowInfo.isEvil()} 对 {@code <= 1dp} 微型保活窗口的过滤）、
 * 已真实提交帧的可见 {@code TYPE_APPLICATION_OVERLAY} 窗口，避免国产 ROM 在省电或后台管控下将本进程打入 cgroup 冻结。
 * 息屏期间保持静态挂载（不刷新即零耗电，且系统仍可正常休眠），确保亮屏瞬间可触发系统 {@code scron_topview}/{@code unlock_topview} 自动解冻进程。
 */
public class SentinelOverlayManager {

    private static final String TAG = "SentinelOverlay";
    private static final int SENTINEL_BG_COLOR = 0x02000000;
    private static final float SENTINEL_WINDOW_ALPHA = 0.1f;
    private static final float SENTINEL_SIZE_DP = 2.0f;
    private static final int MIN_SENTINEL_SIZE_PX = 2;

    private final Context windowContext;
    private final WindowManager windowManager;
    private final AppSettingsManager appSettingsManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private SentinelView sentinelView;
    private WindowManager.LayoutParams sentinelLayoutParams;
    private int mountedSizePx = 0;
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
        evaluateOnMainThread("service_start");
    }

    /**
     * 亮屏/息屏状态变化时更新挂载状态（息屏保持静态挂载以便亮屏自动解冻）。
     */
    public void onScreenInteractiveChanged(boolean interactive) {
        if (!interactive) {
            return;
        }
        runOnMainThread(() -> {
            if (destroyed) {
                return;
            }
            evaluateAndApply("screen_on");
        });
    }

    /**
     * 重新读取省电模式、显示密度及配置并应用挂载状态。
     */
    public void refresh(String reason) {
        runOnMainThread(() -> {
            if (destroyed) {
                return;
            }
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
        if (destroyed || windowManager == null || windowContext == null) {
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

    private void mount(String reason) {
        if (windowManager == null || windowContext == null) {
            return;
        }
        int desiredSizePx = resolveSentinelSizePx(windowContext);
        if (sentinelView != null) {
            if (desiredSizePx != mountedSizePx && sentinelLayoutParams != null) {
                sentinelLayoutParams.width = desiredSizePx;
                sentinelLayoutParams.height = desiredSizePx;
                try {
                    windowManager.updateViewLayout(sentinelView, sentinelLayoutParams);
                    mountedSizePx = desiredSizePx;
                    Log.d(TAG, "哨兵悬浮窗尺寸已更新: " + desiredSizePx + "px, 原因=" + reason);
                } catch (Exception e) {
                    Log.w(TAG, "更新哨兵悬浮窗尺寸失败, 原因=" + reason, e);
                }
            }
            return;
        }
        SentinelView view = new SentinelView(windowContext);
        WindowManager.LayoutParams params = buildLayoutParams(desiredSizePx);
        try {
            windowManager.addView(view, params);
            sentinelView = view;
            sentinelLayoutParams = params;
            mountedSizePx = desiredSizePx;
            Log.d(TAG, "哨兵悬浮窗已挂载(" + desiredSizePx + "px), 原因=" + reason);
        } catch (Exception e) {
            sentinelView = null;
            sentinelLayoutParams = null;
            mountedSizePx = 0;
            Log.w(TAG, "挂载哨兵悬浮窗失败, 原因=" + reason, e);
        }
    }

    private void unmount(String reason) {
        if (sentinelView == null) {
            return;
        }
        SentinelView viewToRemove = sentinelView;
        sentinelView = null;
        sentinelLayoutParams = null;
        mountedSizePx = 0;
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

    static int resolveSentinelSizePx(Context context) {
        float density = 1.0f;
        if (context != null) {
            try {
                float candidate = context.getResources().getDisplayMetrics().density;
                if (candidate > 0f) {
                    density = candidate;
                }
            } catch (Exception ignored) {
            }
        }
        int romEvilThresholdPx = Math.max(1, (int) (1.0f * density));
        int targetPx = (int) Math.ceil(SENTINEL_SIZE_DP * density);
        return Math.max(MIN_SENTINEL_SIZE_PX, Math.max(romEvilThresholdPx + 1, targetPx));
    }

    private static WindowManager.LayoutParams buildLayoutParams(int sizePx) {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams();
        params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        params.width = sizePx;
        params.height = sizePx;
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
