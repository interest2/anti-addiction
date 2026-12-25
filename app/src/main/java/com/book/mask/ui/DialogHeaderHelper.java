package com.book.mask.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.book.mask.R;

import java.lang.ref.WeakReference;

/**
 * 统一构造带右上角关闭（×）按钮的弹窗标题栏。
 * 关闭按钮统一调用 dialog.cancel()，确保 OnCancelListener 与 OnDismissListener 均正常触发。
 */
public final class DialogHeaderHelper {

    private DialogHeaderHelper() {
    }

    public static android.app.AlertDialog createClosable(
            android.app.AlertDialog.Builder builder, CharSequence title) {
        return createClosableInternal(builder, title, null, false);
    }

    public static android.app.AlertDialog createClosable(
            android.app.AlertDialog.Builder builder, @StringRes int titleRes) {
        return createClosableInternal(builder, builder.getContext().getString(titleRes), null, false);
    }

    public static android.app.AlertDialog createClosable(
            android.app.AlertDialog.Builder builder,
            CharSequence title,
            @Nullable CharSequence subtitle) {
        return createClosableInternal(builder, title, subtitle, false);
    }

    public static android.app.AlertDialog createClosableCentered(
            android.app.AlertDialog.Builder builder, CharSequence title) {
        return createClosableInternal(builder, title, null, true);
    }

    public static androidx.appcompat.app.AlertDialog createClosable(
            androidx.appcompat.app.AlertDialog.Builder builder, @StringRes int titleRes) {
        Context ctx = builder.getContext();
        View header = inflateHeader(ctx, ctx.getString(titleRes), null, false);
        ImageButton closeBtn = header.findViewById(R.id.btn_dialog_close);
        androidx.appcompat.app.AlertDialog dialog = builder
                .setCustomTitle(header)
                .create();
        closeBtn.setOnClickListener(v -> dialog.cancel());
        bindAutoDismissOnDestroy(dialog, header, ctx);
        DialogAutoDismissController.attachDefault(dialog, ctx);
        DialogOutsideDismissCoordinator.attach(dialog, ctx);
        return dialog;
    }

    public static View attachClosableTitle(android.app.AlertDialog dialog, CharSequence title) {
        Context ctx = dialog.getContext();
        View header = inflateHeader(ctx, title, null, false);
        ImageButton closeBtn = header.findViewById(R.id.btn_dialog_close);
        closeBtn.setOnClickListener(v -> dialog.cancel());
        dialog.setCustomTitle(header);
        bindAutoDismissOnDestroy(dialog, header, ctx);
        DialogAutoDismissController.attachDefault(dialog, ctx);
        DialogOutsideDismissCoordinator.attach(dialog, ctx);
        return header;
    }

    public static void setCanceledOnTouchOutside(Dialog dialog, boolean cancel) {
        if (dialog == null) {
            return;
        }
        DialogOutsideDismissCoordinator.setCanceledOnTouchOutside(dialog, cancel);
    }

    public static void setCloseButtonEnabled(android.app.AlertDialog dialog, boolean enabled) {
        if (dialog == null) {
            return;
        }
        View closeBtn = dialog.findViewById(R.id.btn_dialog_close);
        if (closeBtn != null) {
            closeBtn.setEnabled(enabled);
            closeBtn.setAlpha(enabled ? 1f : 0.35f);
        }
    }

    private static android.app.AlertDialog createClosableInternal(
            android.app.AlertDialog.Builder builder,
            CharSequence title,
            @Nullable CharSequence subtitle,
            boolean centered) {
        View header = inflateHeader(builder.getContext(), title, subtitle, centered);
        ImageButton closeBtn = header.findViewById(R.id.btn_dialog_close);
        android.app.AlertDialog dialog = builder
                .setCustomTitle(header)
                .create();
        closeBtn.setOnClickListener(v -> dialog.cancel());
        bindAutoDismissOnDestroy(dialog, header, builder.getContext());
        DialogAutoDismissController.attachDefault(dialog, builder.getContext());
        DialogOutsideDismissCoordinator.attach(dialog, builder.getContext());
        return dialog;
    }

    /**
     * 监听宿主 LifecycleOwner 的 ON_DESTROY 自动关闭弹窗，防止 Activity 重建时产生
     * WindowLeaked，并让调用方的 OnDismissListener 得以正常触发以释放定时器/轮询。
     */
    private static void bindAutoDismissOnDestroy(Dialog dialog, View header, Context context) {
        LifecycleOwner owner = findLifecycleOwner(context);
        Lifecycle lifecycle = owner != null ? owner.getLifecycle() : null;
        if (lifecycle != null && lifecycle.getCurrentState() == Lifecycle.State.DESTROYED) {
            header.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    tightenTitleDividerGap(dialog);
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                }
            });
            return;
        }
        WeakReference<Dialog> dialogRef = new WeakReference<>(dialog);
        LifecycleEventObserver observer = lifecycle == null ? null : (source, event) -> {
            if (event != Lifecycle.Event.ON_DESTROY) {
                return;
            }
            Dialog target = dialogRef.get();
            if (target != null && target.isShowing()) {
                try {
                    target.dismiss();
                } catch (IllegalArgumentException ignored) {
                    // 宿主窗口已分离时安全忽略
                }
            }
        };
        if (lifecycle != null) {
            lifecycle.addObserver(observer);
        }
        header.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                tightenTitleDividerGap(dialog);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (lifecycle != null) {
                    lifecycle.removeObserver(observer);
                }
            }
        });
    }

    private static void tightenTitleDividerGap(Dialog dialog) {
        if (dialog == null) {
            return;
        }
        Context context = dialog.getContext();
        int androidDividerId =
                context.getResources().getIdentifier("titleDividerNoCustom", "id", "android");
        View divider = androidDividerId != 0 ? dialog.findViewById(androidDividerId) : null;
        if (divider == null) {
            divider = dialog.findViewById(androidx.appcompat.R.id.titleDividerNoCustom);
        }
        if (divider == null || divider.getVisibility() != View.VISIBLE) {
            return;
        }
        int selectListId =
                context.getResources().getIdentifier("select_dialog_listview", "id", "android");
        boolean isListDialog = dialog.findViewById(android.R.id.list) != null
                || (selectListId != 0 && dialog.findViewById(selectListId) != null)
                || dialog.findViewById(androidx.appcompat.R.id.select_dialog_listview) != null;
        if (isListDialog) {
            divider.setVisibility(View.GONE);
            return;
        }
        int maxDividerHeight = Math.round(4 * context.getResources().getDisplayMetrics().density);
        ViewGroup.LayoutParams lp = divider.getLayoutParams();
        if (lp != null && lp.height > maxDividerHeight) {
            lp.height = maxDividerHeight;
            divider.setLayoutParams(lp);
        }
    }

    @Nullable
    static LifecycleOwner findLifecycleOwner(@Nullable Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof LifecycleOwner) {
                return (LifecycleOwner) current;
            }
            Context next = ((ContextWrapper) current).getBaseContext();
            if (next == current) {
                break;
            }
            current = next;
        }
        return current instanceof LifecycleOwner ? (LifecycleOwner) current : null;
    }

    private static View inflateHeader(
            Context context,
            CharSequence title,
            @Nullable CharSequence subtitle,
            boolean centered) {
        View header = LayoutInflater.from(context)
                .inflate(R.layout.dialog_header_closable, null);
        View startSpacer = header.findViewById(R.id.view_dialog_title_start_spacer);
        TextView titleView = header.findViewById(R.id.tv_dialog_title);
        TextView subtitleView = header.findViewById(R.id.tv_dialog_subtitle);

        titleView.setText(title);
        if (subtitle != null && subtitle.length() > 0) {
            subtitleView.setText(subtitle);
            subtitleView.setVisibility(View.VISIBLE);
        } else {
            subtitleView.setVisibility(View.GONE);
        }

        if (centered) {
            float density = context.getResources().getDisplayMetrics().density;
            int pad12 = Math.round(12 * density);
            header.setPaddingRelative(
                    pad12,
                    header.getPaddingTop(),
                    header.getPaddingEnd(),
                    header.getPaddingBottom());
            startSpacer.setVisibility(View.VISIBLE);
            titleView.setGravity(Gravity.CENTER_HORIZONTAL);
            if (subtitle != null && subtitle.length() > 0) {
                subtitleView.setGravity(Gravity.CENTER_HORIZONTAL);
            }
        }
        return header;
    }
}
