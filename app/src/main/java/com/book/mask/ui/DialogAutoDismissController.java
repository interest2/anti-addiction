package com.book.mask.ui;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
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

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.book.mask.constant.Const;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * 基于 {@link SystemClock#elapsedRealtime()} 的弹窗后台自动关闭控制器。
 *
 * <p>仅在宿主退到后台或锁屏（{@code ON_STOP}）时按完整 {@code timeoutMs} 启动倒计时；
 * 定时内回到前台（且已解锁）立即取消本次计时，下次退到后台时重新按完整时长计算；
 * 同一时刻存在父子弹窗叠加时，退后台后父弹窗截止时间会自动向其上方仍显示的子弹窗对齐。
 *
 * <p>通过 5 层触发机制尽量确保弹窗在后台或亮屏时即已静默无动画关闭，避免回到本 APP 时才播放退出动画：
 * <ol>
 *   <li>主线程 {@link Handler#postDelayed(Runnable, long)} 精确定时（CPU 唤醒期间）；</li>
 *   <li>{@link AlarmManager#ELAPSED_REALTIME} 回调兜底（覆盖休眠挂起，无需精确闹钟权限）；</li>
 *   <li>进程级共享亮屏/解锁广播（{@code ACTION_SCREEN_ON}/{@code ACTION_USER_PRESENT}），
 *       仅在存在活跃弹窗时动态注册；亮屏时重校准 Handler 休眠漂移，解锁且宿主在前台时取消倒计时；</li>
 *   <li>{@link #checkOverdueIfAny()} 供无障碍服务在极低开销下于后台触发静默关闭；</li>
 *   <li>{@link #checkActiveControllersForHostReturn()} 供宿主 {@code onRestart()} 及生命周期回调在可见前兜底。</li>
 * </ol>
 *
 * <p>同时在弹窗活跃期间（API 33+）临时关闭宿主 Activity 的 {@code recentsScreenshotEnabled}，
 * 配合与页面背景一致的 {@code TaskDescription} 背景色避免系统缓存带弹窗的旧 {@code TaskSnapshot}；
 * 并在 {@code ON_STOP} 提前置零弹窗退出动画，消除休眠唤醒后异步 {@code relayoutWindow} 竞态。
 */
public final class DialogAutoDismissController {

    @FunctionalInterface
    public interface DismissAction {
        void dismiss(boolean silent);
    }

    public static final String DEFAULT_ALARM_TAG = "default_dialog_auto_dismiss";
    private static final long NO_DEADLINE = Long.MAX_VALUE;
    private static final long RESTORE_RECENTS_SCREENSHOT_DELAY_MS = 250L;

    private static volatile Handler mainHandler;
    private static final List<DialogAutoDismissController> ACTIVE_CONTROLLERS = new ArrayList<>();
    private static final WeakHashMap<Activity, HostSnapshotGuardState> HOST_SNAPSHOT_STATES =
            new WeakHashMap<>();
    private static volatile long earliestDismissAtElapsedMs = NO_DEADLINE;
    private static volatile boolean overdueCheckDispatched = false;
    private static Context receiverAppContext;
    private static BroadcastReceiver screenWakeReceiver;

    private static final class HostSnapshotGuardState {
        boolean screenshotDisabled = false;
        boolean hasTaskDescriptionColor = false;
        int lastTaskDescriptionColor = 0;
        @Nullable
        Runnable pendingRestoreRunnable = null;
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class Api33Impl {
        private Api33Impl() {
        }

        static void setRecentsScreenshotEnabled(@NonNull Activity activity, boolean enabled) {
            try {
                activity.setRecentsScreenshotEnabled(enabled);
            } catch (RuntimeException ignored) {
            }
        }

        static void setTaskDescriptionBackgroundColor(
                @NonNull Activity activity, @ColorInt int opaqueColor) {
            try {
                ActivityManager.TaskDescription taskDescription =
                        new ActivityManager.TaskDescription.Builder()
                                .setBackgroundColor(opaqueColor)
                                .build();
                activity.setTaskDescription(taskDescription);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private final Context appContext;
    private final WeakReference<Activity> hostActivityRef;
    private final Dialog dialog;
    @Nullable
    private final Lifecycle lifecycle;
    private final long timeoutMs;
    private final String alarmTag;
    @Nullable
    private final DismissAction dismissAction;
    private final boolean defaultController;
    private long dismissAtElapsedMs = NO_DEADLINE;
    private int savedWindowAnimations = 0;
    private boolean windowAnimationsSuppressed = false;
    private boolean armed = false;
    private boolean started = false;
    private boolean released = false;
    private boolean alarmScheduled = false;

    private final Runnable checkRunnable = () -> checkActiveControllers(false);

    private final AlarmManager.OnAlarmListener alarmListener = () -> {
        alarmScheduled = false;
        checkActiveControllers(false);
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
        Activity resolvedActivity = findActivity(context);
        if (resolvedActivity == null) {
            resolvedActivity = findActivity(dialog.getContext());
        }
        this.hostActivityRef = new WeakReference<>(resolvedActivity);
        Context resolvedAppContext = context.getApplicationContext();
        this.appContext = resolvedAppContext != null ? resolvedAppContext : context;
        this.dialog = dialog;
        this.lifecycle = lifecycle;
        this.timeoutMs = Math.max(0L, timeoutMs);
        this.alarmTag = alarmTag;
        this.dismissAction = dismissAction;
        this.defaultController = defaultController;
        this.lifecycleObserver = (source, event) -> {
            switch (event) {
                case ON_START:
                case ON_RESUME:
                    onHostForegroundCandidate();
                    break;
                case ON_STOP:
                    if (!released && !armed) {
                        armForBackground(SystemClock.elapsedRealtime());
                    }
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
        started = true;
        registerActiveController(this);
        if (!defaultController) {
            releaseDefaultControllersFor(dialog);
        }
        if (lifecycle != null) {
            lifecycle.addObserver(lifecycleObserver);
        }
        boolean shouldArmNow = lifecycle == null
                || !isHostStarted()
                || (!isForegroundResumed() && isKeyguardLocked(appContext));
        if (shouldArmNow) {
            armForBackground(SystemClock.elapsedRealtime());
        }
    }

    /**
     * 为弹窗挂载默认的 10 分钟后台/锁屏自动关闭控制器（需在 {@link DialogOutsideDismissCoordinator#attach} 之前调用）。
     * 弹窗仅在退到后台或锁屏时开始计时，回到前台且未超时即取消；若弹窗随后或此前已启动专用（自定义时长）控制器，默认控制器会自动让位。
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
        if (released || !armed || newDismissAtElapsedMs == NO_DEADLINE) {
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
        armed = false;
        dismissAtElapsedMs = NO_DEADLINE;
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

    /**
     * 同步宿主 Activity 的 {@code TaskDescription} 背景色（API 33+），确保系统在
     * {@code SNAPSHOT_MODE_APP_THEME} 兜底模式下使用与当前深浅色页面一致的纯色背景。
     */
    public static void syncHostTaskDescriptionBackground(
            @NonNull Activity activity, @ColorInt int backgroundColor) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        int opaqueColor = backgroundColor | 0xFF000000;
        synchronized (ACTIVE_CONTROLLERS) {
            HostSnapshotGuardState state = HOST_SNAPSHOT_STATES.get(activity);
            if (state == null) {
                state = new HostSnapshotGuardState();
                HOST_SNAPSHOT_STATES.put(activity, state);
            }
            if (state.hasTaskDescriptionColor && state.lastTaskDescriptionColor == opaqueColor) {
                return;
            }
            state.hasTaskDescriptionColor = true;
            state.lastTaskDescriptionColor = opaqueColor;
        }
        Api33Impl.setTaskDescriptionBackgroundColor(activity, opaqueColor);
    }

    /**
     * 供宿主 Activity 在 {@code onResume()} 或重新获得窗口焦点时通知：若当前已无活跃弹窗，
     * 则延迟恢复最近任务截图能力。
     */
    public static void onHostActivityForegroundReady(@NonNull Activity activity) {
        scheduleRestoreRecentsScreenshotIfEligible(activity);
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

    static boolean shouldRestoreRecentsScreenshot(
            boolean hasActiveDialogForHost,
            boolean activityUsable,
            boolean hostResumed,
            boolean hasWindowFocus,
            boolean keyguardLocked) {
        return !hasActiveDialogForHost
                && activityUsable
                && hostResumed
                && hasWindowFocus
                && !keyguardLocked;
    }

    @Nullable
    static Activity findActivity(@Nullable Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            Context next = ((ContextWrapper) current).getBaseContext();
            if (next == current) {
                break;
            }
            current = next;
        }
        return current instanceof Activity ? (Activity) current : null;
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

    private void onHostForegroundCandidate() {
        checkActiveControllers(true);
        if (!released && armed && isHostStarted() && !isKeyguardLocked(appContext)) {
            disarmForForeground();
        }
    }

    private void armForBackground(long nowElapsedMs) {
        if (released || !started || armed || !dialog.isShowing()) {
            return;
        }
        List<DialogAutoDismissController> rescheduleList = null;
        synchronized (ACTIVE_CONTROLLERS) {
            armed = true;
            dismissAtElapsedMs = nowElapsedMs + timeoutMs;
            long maxUpperDeadline = 0L;
            for (int i = ACTIVE_CONTROLLERS.size() - 1; i >= 0; i--) {
                DialogAutoDismissController ctrl = ACTIVE_CONTROLLERS.get(i);
                if (ctrl.released || !ctrl.armed || !ctrl.dialog.isShowing()) {
                    continue;
                }
                if (maxUpperDeadline > ctrl.dismissAtElapsedMs) {
                    ctrl.dismissAtElapsedMs = maxUpperDeadline;
                    if (ctrl != this) {
                        if (rescheduleList == null) {
                            rescheduleList = new ArrayList<>();
                        }
                        rescheduleList.add(ctrl);
                    }
                }
                maxUpperDeadline = Math.max(maxUpperDeadline, ctrl.dismissAtElapsedMs);
            }
            recomputeEarliestDeadlineLocked();
        }
        suppressDialogExitAnimationForBackground();
        rescheduleAlarm();
        checkNow(false);
        if (rescheduleList != null) {
            for (DialogAutoDismissController ctrl : rescheduleList) {
                ctrl.rescheduleAlarm();
                ctrl.checkNow(false);
            }
        }
    }

    private void disarmForForeground() {
        if (!armed) {
            return;
        }
        armed = false;
        dismissAtElapsedMs = NO_DEADLINE;
        restoreDialogExitAnimationForForeground();
        getMainHandler().removeCallbacks(checkRunnable);
        cancelAlarm();
        if (started && !released) {
            recomputeEarliestDeadline();
        }
    }

    private void suppressDialogExitAnimationForBackground() {
        if (windowAnimationsSuppressed) {
            return;
        }
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        WindowManager.LayoutParams attrs = window.getAttributes();
        if (attrs != null && attrs.windowAnimations != 0) {
            savedWindowAnimations = attrs.windowAnimations;
            windowAnimationsSuppressed = true;
            window.setWindowAnimations(0);
        }
    }

    private void restoreDialogExitAnimationForForeground() {
        if (!windowAnimationsSuppressed) {
            return;
        }
        windowAnimationsSuppressed = false;
        int restored = savedWindowAnimations;
        savedWindowAnimations = 0;
        if (restored != 0 && dialog.isShowing()) {
            Window window = dialog.getWindow();
            if (window != null) {
                window.setWindowAnimations(restored);
            }
        }
    }

    private void checkNow(boolean forceSilent) {
        Handler handler = getMainHandler();
        handler.removeCallbacks(checkRunnable);
        if (released || !dialog.isShowing() || !armed) {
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

    private boolean isHostStarted() {
        return lifecycle != null && lifecycle.getCurrentState().isAtLeast(Lifecycle.State.STARTED);
    }

    private boolean isForegroundResumed() {
        return lifecycle != null && lifecycle.getCurrentState().isAtLeast(Lifecycle.State.RESUMED);
    }

    private static boolean isKeyguardLocked(@NonNull Context context) {
        try {
            KeyguardManager km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (RuntimeException ignored) {
            return false;
        }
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
        Activity host = controller.hostActivityRef.get();
        boolean needDisableScreenshot = false;
        Runnable restoreToCancel = null;
        synchronized (ACTIVE_CONTROLLERS) {
            if (!ACTIVE_CONTROLLERS.contains(controller)) {
                ACTIVE_CONTROLLERS.add(controller);
            }
            recomputeEarliestDeadlineLocked();
            ensureScreenWakeReceiverLocked(controller.appContext);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && host != null) {
                HostSnapshotGuardState state = HOST_SNAPSHOT_STATES.get(host);
                if (state == null) {
                    state = new HostSnapshotGuardState();
                    HOST_SNAPSHOT_STATES.put(host, state);
                }
                if (state.pendingRestoreRunnable != null) {
                    restoreToCancel = state.pendingRestoreRunnable;
                    state.pendingRestoreRunnable = null;
                }
                if (!state.screenshotDisabled && !host.isDestroyed()) {
                    state.screenshotDisabled = true;
                    needDisableScreenshot = true;
                }
            }
        }
        if (restoreToCancel != null) {
            getMainHandler().removeCallbacks(restoreToCancel);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && needDisableScreenshot && host != null) {
            applyRecentsScreenshotDisabled(host);
        }
    }

    private static void unregisterActiveController(DialogAutoDismissController controller) {
        Activity host = controller.hostActivityRef.get();
        synchronized (ACTIVE_CONTROLLERS) {
            ACTIVE_CONTROLLERS.remove(controller);
            recomputeEarliestDeadlineLocked();
            if (ACTIVE_CONTROLLERS.isEmpty()) {
                unregisterScreenWakeReceiverLocked();
            }
        }
        scheduleRestoreRecentsScreenshotIfEligible(host);
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static void applyRecentsScreenshotDisabled(@NonNull Activity host) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Api33Impl.setRecentsScreenshotEnabled(host, false);
        } else {
            WeakReference<Activity> hostRef = new WeakReference<>(host);
            getMainHandler().post(() -> {
                Activity target = hostRef.get();
                if (target != null && !target.isDestroyed()) {
                    Api33Impl.setRecentsScreenshotEnabled(target, false);
                }
            });
        }
    }

    private static boolean hasActiveControllerForHostLocked(@NonNull Activity activity) {
        for (DialogAutoDismissController ctrl : ACTIVE_CONTROLLERS) {
            if (!ctrl.released && ctrl.hostActivityRef.get() == activity && ctrl.dialog.isShowing()) {
                return true;
            }
        }
        return false;
    }

    private static void scheduleRestoreRecentsScreenshotIfEligible(@Nullable Activity activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || activity == null) {
            return;
        }
        Runnable previousToCancel = null;
        Runnable scheduled = null;
        synchronized (ACTIVE_CONTROLLERS) {
            HostSnapshotGuardState state = HOST_SNAPSHOT_STATES.get(activity);
            if (state == null || !state.screenshotDisabled) {
                return;
            }
            if (state.pendingRestoreRunnable != null) {
                previousToCancel = state.pendingRestoreRunnable;
                state.pendingRestoreRunnable = null;
            }
            if (hasActiveControllerForHostLocked(activity)) {
                // 仍有活跃弹窗时只取消待恢复任务
            } else {
                WeakReference<Activity> activityRef = new WeakReference<>(activity);
                Runnable[] holder = new Runnable[1];
                holder[0] = () -> {
                    Activity target = activityRef.get();
                    if (target == null) {
                        return;
                    }
                    boolean activityUsable = !target.isFinishing() && !target.isDestroyed();
                    boolean hostResumed = !(target instanceof LifecycleOwner)
                            || ((LifecycleOwner) target).getLifecycle().getCurrentState()
                                    .isAtLeast(Lifecycle.State.RESUMED);
                    boolean hasWindowFocus = target.hasWindowFocus();
                    boolean keyguardLocked = isKeyguardLocked(target);
                    boolean shouldApplyEnable = false;
                    synchronized (ACTIVE_CONTROLLERS) {
                        HostSnapshotGuardState current = HOST_SNAPSHOT_STATES.get(target);
                        if (current == null || current.pendingRestoreRunnable != holder[0]) {
                            return;
                        }
                        current.pendingRestoreRunnable = null;
                        boolean hasActive = hasActiveControllerForHostLocked(target);
                        if (current.screenshotDisabled && shouldRestoreRecentsScreenshot(
                                hasActive, activityUsable, hostResumed, hasWindowFocus, keyguardLocked)) {
                            current.screenshotDisabled = false;
                            shouldApplyEnable = true;
                        }
                    }
                    if (shouldApplyEnable) {
                        Api33Impl.setRecentsScreenshotEnabled(target, true);
                    }
                };
                state.pendingRestoreRunnable = holder[0];
                scheduled = holder[0];
            }
        }
        Handler handler = getMainHandler();
        if (previousToCancel != null) {
            handler.removeCallbacks(previousToCancel);
        }
        if (scheduled != null) {
            handler.postDelayed(scheduled, RESTORE_RECENTS_SCREENSHOT_DELAY_MS);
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

    private static void handleUserPresent() {
        checkActiveControllers(true);
        List<DialogAutoDismissController> snapshot;
        synchronized (ACTIVE_CONTROLLERS) {
            if (ACTIVE_CONTROLLERS.isEmpty()) {
                return;
            }
            snapshot = new ArrayList<>(ACTIVE_CONTROLLERS);
        }
        for (DialogAutoDismissController ctrl : snapshot) {
            if (!ctrl.released
                    && ctrl.armed
                    && ctrl.isHostStarted()
                    && !isKeyguardLocked(ctrl.appContext)) {
                ctrl.disarmForForeground();
            }
        }
    }

    private static void onDialogWindowRegainedFocus(@NonNull Dialog targetDialog) {
        List<DialogAutoDismissController> matched = null;
        synchronized (ACTIVE_CONTROLLERS) {
            for (DialogAutoDismissController ctrl : ACTIVE_CONTROLLERS) {
                if (ctrl.dialog == targetDialog) {
                    if (matched == null) {
                        matched = new ArrayList<>();
                    }
                    matched.add(ctrl);
                }
            }
        }
        if (matched != null) {
            for (DialogAutoDismissController ctrl : matched) {
                ctrl.onHostForegroundCandidate();
            }
        }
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
                if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    checkActiveControllers(true);
                } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                    handleUserPresent();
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
            if (hasFocus) {
                onDialogWindowRegainedFocus(dialog);
            }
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
