package com.book.mask.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Build;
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

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 统一修复可关闭弹窗刚打开及边缘轻点背景不易关闭的问题：
 * 1. 弹窗获焦后再启用 {@link WindowManager.LayoutParams#FLAG_DIM_BEHIND}，避免暗层先于焦点导致系统丢弃触摸；
 * 2. 在 {@link Window.Callback#dispatchTouchEvent} 的 ACTION_DOWN 阶段按 {@code android.R.id.content}
 *    可见边界判定外部点击，避免透明 16dp inset 与 windowTouchSlop 吞掉边缘轻点；
 * 3. 通过活跃弹窗弱引用栈接管弹窗未获焦前落到宿主 Activity 或下层父弹窗的早期触摸，避免漏关或点穿底层控件。
 */
public final class DialogOutsideDismissCoordinator {

    public interface Host {
        DialogOutsideDismissCoordinator getDialogOutsideDismissCoordinator();
    }

    private final List<WeakReference<DismissWindowCallback>> activeStack = new ArrayList<>();
    private long suppressedActivityGestureDownTime = Long.MIN_VALUE;

    public boolean consumeTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (suppressedActivityGestureDownTime != Long.MIN_VALUE) {
            if (event.getDownTime() == suppressedActivityGestureDownTime) {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    suppressedActivityGestureDownTime = Long.MIN_VALUE;
                }
                return true;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                suppressedActivityGestureDownTime = Long.MIN_VALUE;
            }
        }
        DismissWindowCallback top = peekTopShowing();
        if (top == null) {
            return false;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            suppressedActivityGestureDownTime = event.getDownTime();
        }
        top.handleUnderlyingWindowTouch(event);
        return true;
    }

    static void attach(Dialog dialog, @Nullable Context context) {
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        Window.Callback original = window.getCallback();
        if (original == null || original instanceof DismissWindowCallback) {
            return;
        }
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        DialogOutsideDismissCoordinator coordinator =
                findCoordinator(context != null ? context : dialog.getContext());
        window.setCallback(new DismissWindowCallback(dialog, window, original, coordinator));
    }

    static void setCanceledOnTouchOutside(Dialog dialog, boolean cancel) {
        dialog.setCanceledOnTouchOutside(cancel);
        Window window = dialog.getWindow();
        if (window != null && window.getCallback() instanceof DismissWindowCallback) {
            ((DismissWindowCallback) window.getCallback()).outsideTouchDismissEnabled = cancel;
        }
    }

    @Nullable
    private static DialogOutsideDismissCoordinator findCoordinator(@Nullable Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Host) {
                return ((Host) current).getDialogOutsideDismissCoordinator();
            }
            Context next = ((ContextWrapper) current).getBaseContext();
            if (next == current) {
                break;
            }
            current = next;
        }
        return current instanceof Host ? ((Host) current).getDialogOutsideDismissCoordinator() : null;
    }

    private void onDialogOpening(DismissWindowCallback callback) {
        Iterator<WeakReference<DismissWindowCallback>> it = activeStack.iterator();
        while (it.hasNext()) {
            DismissWindowCallback entry = it.next().get();
            if (entry == null || entry == callback || !entry.isDialogShowing()) {
                it.remove();
            }
        }
        activeStack.add(new WeakReference<>(callback));
    }

    private void ensureRegistered(DismissWindowCallback callback) {
        boolean found = false;
        Iterator<WeakReference<DismissWindowCallback>> it = activeStack.iterator();
        while (it.hasNext()) {
            DismissWindowCallback entry = it.next().get();
            if (entry == null || (entry != callback && !entry.isDialogShowing())) {
                it.remove();
            } else if (entry == callback) {
                found = true;
            }
        }
        if (!found) {
            activeStack.add(new WeakReference<>(callback));
        }
    }

    private void onDialogDetached(DismissWindowCallback callback) {
        Iterator<WeakReference<DismissWindowCallback>> it = activeStack.iterator();
        while (it.hasNext()) {
            DismissWindowCallback entry = it.next().get();
            if (entry == null || entry == callback) {
                it.remove();
            }
        }
    }

    @Nullable
    private DismissWindowCallback peekTopShowing() {
        for (int i = activeStack.size() - 1; i >= 0; i--) {
            DismissWindowCallback entry = activeStack.get(i).get();
            if (entry == null || !entry.isDialogShowing()) {
                activeStack.remove(i);
                continue;
            }
            return entry;
        }
        return null;
    }

    private static final class DismissWindowCallback implements Window.Callback {
        private final Dialog dialog;
        private final Window window;
        private final Window.Callback wrapped;
        @Nullable
        private final DialogOutsideDismissCoordinator coordinator;
        private boolean dimRestored = false;
        private boolean outsideTouchDismissEnabled = true;
        private long suppressedGestureDownTime = Long.MIN_VALUE;

        DismissWindowCallback(
                Dialog dialog,
                Window window,
                Window.Callback wrapped,
                @Nullable DialogOutsideDismissCoordinator coordinator) {
            this.dialog = dialog;
            this.window = window;
            this.wrapped = wrapped;
            this.coordinator = coordinator;
        }

        boolean isDialogShowing() {
            return dialog.isShowing();
        }

        void handleUnderlyingWindowTouch(MotionEvent event) {
            if (event.getActionMasked() != MotionEvent.ACTION_DOWN || !outsideTouchDismissEnabled) {
                return;
            }
            float x = event.getRawX();
            float y = event.getRawY();
            View content = dialog.findViewById(android.R.id.content);
            if (content == null) {
                return;
            }
            if (content.isLaidOut()) {
                cancelIfOutsideContent(x, y);
            } else {
                content.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                    @Override
                    public void onLayoutChange(View v, int left, int top, int right, int bottom,
                            int oldLeft, int oldTop, int oldRight, int oldBottom) {
                        content.removeOnLayoutChangeListener(this);
                        content.post(() -> {
                            if (outsideTouchDismissEnabled) {
                                cancelIfOutsideContent(x, y);
                            }
                        });
                    }
                });
            }
        }

        private boolean cancelIfOutsideContent(float rawX, float rawY) {
            if (!dialog.isShowing()) {
                return false;
            }
            View content = dialog.findViewById(android.R.id.content);
            if (content == null || !content.isLaidOut()) {
                return false;
            }
            int[] origin = new int[2];
            content.getLocationOnScreen(origin);
            if (rawX >= origin[0] && rawX < origin[0] + content.getWidth()
                    && rawY >= origin[1] && rawY < origin[1] + content.getHeight()) {
                return false;
            }
            dialog.cancel();
            return true;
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
            int action = event.getActionMasked();
            if (suppressedGestureDownTime != Long.MIN_VALUE) {
                if (event.getDownTime() == suppressedGestureDownTime) {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        suppressedGestureDownTime = Long.MIN_VALUE;
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_DOWN) {
                    suppressedGestureDownTime = Long.MIN_VALUE;
                }
            }
            if (coordinator != null) {
                DismissWindowCallback top = coordinator.peekTopShowing();
                if (top != null && top != this) {
                    if (action == MotionEvent.ACTION_DOWN) {
                        suppressedGestureDownTime = event.getDownTime();
                    }
                    top.handleUnderlyingWindowTouch(event);
                    return true;
                }
            }
            if (action == MotionEvent.ACTION_DOWN
                    && outsideTouchDismissEnabled
                    && cancelIfOutsideContent(event.getRawX(), event.getRawY())) {
                suppressedGestureDownTime = event.getDownTime();
                return true;
            }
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
            if (coordinator != null) {
                coordinator.onDialogOpening(this);
            }
        }

        @Override
        public void onWindowFocusChanged(boolean hasFocus) {
            if (hasFocus && !dimRestored && dialog.isShowing()) {
                dimRestored = true;
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            }
            wrapped.onWindowFocusChanged(hasFocus);
        }

        @Override
        public void onAttachedToWindow() {
            wrapped.onAttachedToWindow();
            if (coordinator != null) {
                coordinator.ensureRegistered(this);
            }
        }

        @Override
        public void onDetachedFromWindow() {
            if (coordinator != null) {
                coordinator.onDialogDetached(this);
            }
            dimRestored = false;
            suppressedGestureDownTime = Long.MIN_VALUE;
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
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
