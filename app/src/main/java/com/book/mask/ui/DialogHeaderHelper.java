package com.book.mask.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.book.mask.R;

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
        return dialog;
    }

    public static View attachClosableTitle(android.app.AlertDialog dialog, CharSequence title) {
        View header = inflateHeader(dialog.getContext(), title, null, false);
        ImageButton closeBtn = header.findViewById(R.id.btn_dialog_close);
        closeBtn.setOnClickListener(v -> dialog.cancel());
        dialog.setCustomTitle(header);
        return header;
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
        return dialog;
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
