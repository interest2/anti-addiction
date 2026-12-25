package com.book.mask.ui;

import android.app.AlarmManager;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.book.mask.constant.Const;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于 {@link SystemClock#elapsedRealtime()} 的弹窗自动关闭控制器。
 *
 * <p>通过 5 层触发机制尽量确保弹窗在后台或亮屏时即已静默无动画关闭，避免回到本 APP 时才播放退出动画：
 * <ol>
 *   <li>主线程 {@link Handler#postDelayed(Runnable, long)} 精确定时（CPU 唤醒期间）；</li>
 *   <li>{@link AlarmManager#ELAPSED_REALTIME} 回调兜底（覆盖休眠挂起，无需精确闹钟权限）；</li>
 *   <li>进程级共享亮屏/解锁广播（{@code ACTION_SCREEN_ON}/{@code ACTION_USER_PRESENT}），
 *       仅在存在活跃弹窗时动态注册；未超时也会重校准 Handler，消除休眠期间 {@code uptimeMillis} 漂移；</li>
 *   <li>{@link #checkOverdueIfAny()} 供无障碍服务在极低开销下于后台触发静默关闭；</li>
 *   <li>{@link #checkActiveControllersForHostReturn()} 供宿主 {@code onRestart()} 及生命周期回调在可见前兜底。</li>
 * </ol>
 */
public final class DialogAutoDismissController {

    @FunctionalInterface
    public interface DismissAction {
        void dismiss(boolean silent);
    }

    public static final String DEFAULT_ALARM_TAG = "default_dialog_auto_dismiss";

    private static volatile Handler mainHandler;
    private static final List<DialogAutoDismissController> ACTIVE_CONTROLLERS = new ArrayList<>();
    private static volatile long earliestDismissAtElapsedMs = Long.MAX_VALUE;
    private static volatile boolean overdueCheckDispatched = false;
    private static Context receiverAppContext;
    private static BroadcastReceiver screenWakeReceiver;

    private final Context appContext;
    private final Dialog dialog;
    @Nullable
    private final Lifecycle lifecycle;
    private final String alarmTag;
    @Nullable
    private final DismissAction dismissAction;
    private final boolean defaultController;
    private long dismissAtElapsedMs;
    private boolean started = false;
    private boolean released = false;
    private boolean alarmScheduled = false;

    private final Runnable checkRunnable = () -> checkNow(false);

    private final AlarmManager.OnAlarmListener alarmListener = () -> {
        alarmScheduled = false;
        checkNow(false);
    };

    private final LifecycleEventObserver lifecycleObserver;

    public DialogAutoDismissController(
            @NonNull Context context,
            @NonNull Dialog dialog,
            @Nullable Lifecycle lifecycle,
            long timeoutMs,
            @NonNull String alarmTag) {
        this(context, dialog, lifecycle, timeoutMs, alarmTag, null, false);
    }

    public DialogAutoDismissController(
            @NonNull Context context,
            @NonNull Dialog dialog,
            @Nullable Lifecycle lifecycle,
            long timeoutMs,
            @NonNull String alarmTag,
            @Nullable DismissAction dismissAction) {
        this(context, dialog, lifecycle, timeoutMs, alarmTag, dismissAction, false);
    }

    private DialogAutoDismissController(
            @NonNull Context context,
            @NonNull Dialog dialog,
            @Nullable Lifecycle lifecycle,
            long timeoutMs,
            @NonNull String alarmTag,
            @Nullable DismissAction dismissAction,
            boolean defaultController) {
        Context resolvedAppContext = context.getApplicationContext();
        this.appContext = resolvedAppContext != null ? resolvedAppContext : context;
        this.dialog = dialog;
        this.lifecycle = lifecycle;
        this.alarmTag = alarmTag;
        this.dismissAction = dismissAction;
        this.defaultController = defaultController;
        this.dismissAtElapsedMs = SystemClock.elapsedRealtime() + timeoutMs;
        this.lifecycleObserver = (source, event) -> {
            switch (event) {
                case ON_START:
                case ON_RESUME:
                    checkNow(true);
                    break;
                case ON_DESTROY:
                    release();
                    executeDismiss(true);
                    break;
                default:
                    break;
            }
        };
    }

    public void start() {
        if (released || started) {
            return;
        }
        if (shouldSkipDefaultController(defaultController, hasDedicatedControllerFor(dialog))) {
            released = true;
            return;
        }
        if (lifecycle != null && lifecycle.getCurrentState() == Lifecycle.State.DESTROYED) {
            executeDismiss(true);
            return;
        }
        if (!defaultController) {
            releaseDefaultControllersFor(dialog);
        }
        started = true;
        registerActiveController(this);
        if (lifecycle != null) {
            lifecycle.addObserver(lifecycleObserver);
        }
        scheduleAlarm();
        checkNow(false);
    }

    /**
     * 为弹窗挂载默认的 10 分钟后台自动关闭控制器（需在 {@link DialogOutsideDismissCoordinator#attach} 之前调用）。
     * 若弹窗随后或此前已启动专用（自定义时长）控制器，默认控制器会自动让位。
     */
    public static void attachDefault(@NonNull Dialog dialog, @Nullable Context context) {
        attachDefault(dialog, context, Const.DEFAULT_DIALOG_AUTO_DISMISS_MS, DEFAULT_ALARM_TAG);
    }

    public static void attachDefault(
            @NonNull Dialog dialog,
            @Nullable Context context,
            long timeoutMs,
            @NonNull String alarmTag) {
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        Window.Callback original = window.getCallback();
        if (original == null || original instanceof AutoDismissWindowCallback) {
            return;
        }
        Context resolvedContext = context != null ? context : dialog.getContext();
        window.setCallback(new AutoDismissWindowCallback(
                dialog, resolvedContext, original, timeoutMs, alarmTag));
    }

    public void extendTo(long newDismissAtElapsedMs) {
        if (released) {
            return;
        }
        long updated = computeExtendedDeadline(dismissAtElapsedMs, newDismissAtElapsedMs);
        if (updated == dismissAtElapsedMs) {
            return;
        }
        dismissAtElapsedMs = updated;
        if (started) {
            recomputeEarliestDeadline();
            rescheduleAlarm();
            checkNow(false);
        }
    }

    public long getDismissAtElapsedMs() {
        return dismissAtElapsedMs;
    }

    public void release() {
        if (released) {
            return;
        }
        released = true;
        getMainHandler().removeCallbacks(checkRunnable);
        cancelAlarm();
        if (lifecycle != null) {
            lifecycle.removeObserver(lifecycleObserver);
        }
        if (started) {
            unregisterActiveController(this);
        }
    }

    /**
     * 供无障碍事件高频调用的 O(1) 检查入口；仅当存在活跃且已超时的弹窗时才投递到主线程静默关闭。
     */
    public static void checkOverdueIfAny() {
        long earliest = earliestDismissAtElapsedMs;
        if (earliest == Long.MAX_VALUE) {
            return;
        }
        if (SystemClock.elapsedRealtime() < earliest) {
            return;
        }
        if (overdueCheckDispatched) {
            return;
        }
        overdueCheckDispatched = true;
        getMainHandler().post(() -> {
            overdueCheckDispatched = false;
            checkActiveControllers(true);
        });
    }

    /**
     * 供宿主 Activity {@code onRestart()} 在恢复可见前调用，优先静默关闭所有已超时弹窗。
     */
    public static void checkActiveControllersForHostReturn() {
        checkActiveControllers(true);
    }

    public static void checkActiveControllers(boolean forceSilent) {
        List<DialogAutoDismissController> snapshot;
        synchronized (ACTIVE_CONTROLLERS) {
            if (ACTIVE_CONTROLLERS.isEmpty()) {
                return;
            }
            snapshot = new ArrayList<>(ACTIVE_CONTROLLERS);
        }
        // 逆序检查（LIFO），确保子弹窗先于父弹窗关闭
        for (int i = snapshot.size() - 1; i >= 0; i--) {
            snapshot.get(i).checkNow(forceSilent);
        }
    }

    public static void dismissSafely(@Nullable Dialog dialog) {
        if (dialog == null) {
            return;
        }
        try {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (RuntimeException ignored) {
            // 宿主窗口已分离时安全忽略
        }
    }

    public static void dismissSilently(@Nullable Dialog dialog) {
        if (dialog == null) {
            return;
        }
        try {
            if (!dialog.isShowing()) {
                return;
            }
            Window window = dialog.getWindow();
            if (window != null) {
                window.setWindowAnimations(0);
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                View decorView = window.peekDecorView();
                if (decorView != null) {
                    decorView.setVisibility(View.GONE);
                }
            }
            dialog.dismiss();
        } catch (RuntimeException ignored) {
            // 宿主窗口已分离时安全忽略
        }
    }

    static long computeRemainingMs(long dismissAtElapsedMs, long nowElapsedMs) {
        return Math.max(0L, dismissAtElapsedMs - nowElapsedMs);
    }

    static long computeExtendedDeadline(long currentDismissAtElapsedMs, long candidateDismissAtElapsedMs) {
        return Math.max(currentDismissAtElapsedMs, candidateDismissAtElapsedMs);
    }

    static boolean shouldDismissSilently(boolean forceSilent, boolean foregroundResumed) {
        return forceSilent || !foregroundResumed;
    }

    static boolean shouldSkipDefaultController(boolean isDefault, boolean hasDedicatedForDialog) {
        return isDefault && hasDedicatedForDialog;
    }

    static long computeEarliestDeadline(long... deadlines) {
        long earliest = Long.MAX_VALUE;
        if (deadlines == null) {
            return earliest;
        }
        for (long deadline : deadlines) {
            if (deadline < earliest) {
                earliest = deadline;
            }
        }
        return earliest;
    }

    private void checkNow(boolean forceSilent) {
        Handler handler = getMainHandler();
        handler.removeCallbacks(checkRunnable);
        if (released || !dialog.isShowing()) {
            return;
        }
        long remainingMs = computeRemainingMs(dismissAtElapsedMs, SystemClock.elapsedRealtime());
        if (remainingMs <= 0L) {
            boolean silent = shouldDismissSilently(forceSilent, isForegroundResumed());
            release();
            executeDismiss(silent);
            return;
        }
        handler.postDelayed(checkRunnable, remainingMs);
    }

    private boolean isForegroundResumed() {
        return lifecycle != null && lifecycle.getCurrentState().isAtLeast(Lifecycle.State.RESUMED);
    }

    private void executeDismiss(boolean silent) {
        if (dismissAction != null) {
            dismissAction.dismiss(silent);
        } else if (silent) {
            dismissSilently(dialog);
        } else {
            dismissSafely(dialog);
        }
    }

    private void scheduleAlarm() {
        if (released) {
            return;
        }
        AlarmManager alarmManager = (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        try {
            alarmManager.set(
                    AlarmManager.ELAPSED_REALTIME,
                    dismissAtElapsedMs,
                    alarmTag,
                    alarmListener,
                    getMainHandler());
            alarmScheduled = true;
        } catch (RuntimeException ignored) {
            alarmScheduled = false;
        }
    }

    private void rescheduleAlarm() {
        cancelAlarm();
        scheduleAlarm();
    }

    private void cancelAlarm() {
        if (!alarmScheduled) {
            return;
        }
        alarmScheduled = false;
        AlarmManager alarmManager = (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        try {
            alarmManager.cancel(alarmListener);
        } catch (RuntimeException ignored) {
            // 忽略系统侧异常
        }
    }

    private static Handler getMainHandler() {
        Handler handler = mainHandler;
        if (handler == null) {
            synchronized (DialogAutoDismissController.class) {
                handler = mainHandler;
                if (handler == null) {
                    handler = new Handler(Looper.getMainLooper());
                    mainHandler = handler;
                }
            }
        }
        return handler;
    }

    private static boolean hasDedicatedControllerFor(@NonNull Dialog targetDialog) {
        synchronized (ACTIVE_CONTROLLERS) {
            for (DialogAutoDismissController controller : ACTIVE_CONTROLLERS) {
                if (!controller.defaultController && controller.dialog == targetDialog) {
                    return true;
                }
            }
            return false;
        }
    }

    private static void releaseDefaultControllersFor(@NonNull Dialog targetDialog) {
        List<DialogAutoDismissController> defaultsToRelease = null;
        synchronized (ACTIVE_CONTROLLERS) {
            for (DialogAutoDismissController controller : ACTIVE_CONTROLLERS) {
                if (controller.defaultController && controller.dialog == targetDialog) {
                    if (defaultsToRelease == null) {
                        defaultsToRelease = new ArrayList<>();
                    }
                    defaultsToRelease.add(controller);
                }
            }
        }
        if (defaultsToRelease != null) {
            for (DialogAutoDismissController controller : defaultsToRelease) {
                controller.release();
            }
        }
    }

    private static void registerActiveController(DialogAutoDismissController controller) {
        synchronized (ACTIVE_CONTROLLERS) {
            if (!ACTIVE_CONTROLLERS.contains(controller)) {
                ACTIVE_CONTROLLERS.add(controller);
            }
            recomputeEarliestDeadlineLocked();
            ensureScreenWakeReceiverLocked(controller.appContext);
        }
    }

    private static void unregisterActiveController(DialogAutoDismissController controller) {
        synchronized (ACTIVE_CONTROLLERS) {
            ACTIVE_CONTROLLERS.remove(controller);
            recomputeEarliestDeadlineLocked();
            if (ACTIVE_CONTROLLERS.isEmpty()) {
                unregisterScreenWakeReceiverLocked();
            }
        }
    }

    private static void recomputeEarliestDeadline() {
        synchronized (ACTIVE_CONTROLLERS) {
            recomputeEarliestDeadlineLocked();
        }
    }

    private static void recomputeEarliestDeadlineLocked() {
        long[] deadlines = new long[ACTIVE_CONTROLLERS.size()];
        for (int i = 0; i < ACTIVE_CONTROLLERS.size(); i++) {
            deadlines[i] = ACTIVE_CONTROLLERS.get(i).dismissAtElapsedMs;
        }
        earliestDismissAtElapsedMs = computeEarliestDeadline(deadlines);
    }

    private static void ensureScreenWakeReceiverLocked(Context appContext) {
        if (screenWakeReceiver != null) {
            return;
        }
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                String action = intent.getAction();
                if (Intent.ACTION_SCREEN_ON.equals(action)
                        || Intent.ACTION_USER_PRESENT.equals(action)) {
                    checkActiveControllers(true);
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        try {
            ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED);
            receiverAppContext = appContext;
            screenWakeReceiver = receiver;
        } catch (RuntimeException ignored) {
            receiverAppContext = null;
            screenWakeReceiver = null;
        }
    }

    private static void unregisterScreenWakeReceiverLocked() {
        if (screenWakeReceiver == null) {
            return;
        }
        BroadcastReceiver receiver = screenWakeReceiver;
        Context appContext = receiverAppContext;
        screenWakeReceiver = null;
        receiverAppContext = null;
        if (appContext != null) {
            try {
                appContext.unregisterReceiver(receiver);
            } catch (RuntimeException ignored) {
                // 忽略已注销情况
            }
        }
    }

    private static final class AutoDismissWindowCallback implements Window.Callback {
        private final Dialog dialog;
        private final Context context;
        private final Window.Callback wrapped;
        private final long timeoutMs;
        private final String alarmTag;
        @Nullable
        private DialogAutoDismissController activeController;

        AutoDismissWindowCallback(
                Dialog dialog,
                Context context,
                Window.Callback wrapped,
                long timeoutMs,
                String alarmTag) {
            this.dialog = dialog;
            this.context = context;
            this.wrapped = wrapped;
            this.timeoutMs = timeoutMs;
            this.alarmTag = alarmTag;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            return wrapped.dispatchKeyEvent(event);
        }

        @Override
        public boolean dispatchKeyShortcutEvent(KeyEvent event) {
            return wrapped.dispatchKeyShortcutEvent(event);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            return wrapped.dispatchTouchEvent(event);
        }

        @Override
        public boolean dispatchTrackballEvent(MotionEvent event) {
            return wrapped.dispatchTrackballEvent(event);
        }

        @Override
        public boolean dispatchGenericMotionEvent(MotionEvent event) {
            return wrapped.dispatchGenericMotionEvent(event);
        }

        @Override
        public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) {
            return wrapped.dispatchPopulateAccessibilityEvent(event);
        }

        @Nullable
        @Override
        public View onCreatePanelView(int featureId) {
            return wrapped.onCreatePanelView(featureId);
        }

        @Override
        public boolean onCreatePanelMenu(int featureId, @NonNull Menu menu) {
            return wrapped.onCreatePanelMenu(featureId, menu);
        }

        @Override
        public boolean onPreparePanel(int featureId, @Nullable View view, @NonNull Menu menu) {
            return wrapped.onPreparePanel(featureId, view, menu);
        }

        @Override
        public boolean onMenuOpened(int featureId, @NonNull Menu menu) {
            return wrapped.onMenuOpened(featureId, menu);
        }

        @Override
        public boolean onMenuItemSelected(int featureId, @NonNull MenuItem item) {
            return wrapped.onMenuItemSelected(featureId, item);
        }

        @Override
        public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) {
            wrapped.onWindowAttributesChanged(attrs);
        }

        @Override
        public void onContentChanged() {
            wrapped.onContentChanged();
        }

        @Override
        public void onWindowFocusChanged(boolean hasFocus) {
            wrapped.onWindowFocusChanged(hasFocus);
        }

        @Override
        public void onAttachedToWindow() {
            wrapped.onAttachedToWindow();
            if (!dialog.isShowing() || hasDedicatedControllerFor(dialog)) {
                return;
            }
            if (activeController != null) {
                activeController.release();
                activeController = null;
            }
            LifecycleOwner owner = DialogHeaderHelper.findLifecycleOwner(context);
            Lifecycle lifecycle = owner != null ? owner.getLifecycle() : null;
            DialogAutoDismissController controller = new DialogAutoDismissController(
                    context,
                    dialog,
                    lifecycle,
                    timeoutMs,
                    alarmTag,
                    null,
                    true);
            activeController = controller;
            controller.start();
        }

        @Override
        public void onDetachedFromWindow() {
            if (activeController != null) {
                activeController.release();
                activeController = null;
            }
            wrapped.onDetachedFromWindow();
        }

        @Override
        public void onPanelClosed(int featureId, @NonNull Menu menu) {
            wrapped.onPanelClosed(featureId, menu);
        }

        @Override
        public boolean onSearchRequested() {
            return wrapped.onSearchRequested();
        }

        @Override
        public boolean onSearchRequested(SearchEvent searchEvent) {
            return wrapped.onSearchRequested(searchEvent);
        }

        @Nullable
        @Override
        public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) {
            return wrapped.onWindowStartingActionMode(callback);
        }

        @Nullable
        @Override
        public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) {
            return wrapped.onWindowStartingActionMode(callback, type);
        }

        @Override
        public void onActionModeStarted(ActionMode mode) {
            wrapped.onActionModeStarted(mode);
        }

        @Override
        public void onActionModeFinished(ActionMode mode) {
            wrapped.onActionModeFinished(mode);
        }

        @Override
        public void onProvideKeyboardShortcuts(
                List<KeyboardShortcutGroup> data, @Nullable Menu menu, int deviceId) {
            wrapped.onProvideKeyboardShortcuts(data, menu, deviceId);
        }

        @Override
        public void onPointerCaptureChanged(boolean hasCapture) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                wrapped.onPointerCaptureChanged(hasCapture);
            }
        }
    }
}
