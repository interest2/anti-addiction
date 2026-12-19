package com.book.mask.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.book.mask.R;
import com.book.mask.constant.Const;

/**
 * 警示语来源选择弹窗：供全局（个性化页）与单 APP（首页卡片设置）共用。
 * 若曾配置过自定义警示语，则在“自定义”右侧以灰色小字展示单行预览（过长以省略号截断）。
 */
public final class HintSourceDialog {

    private HintSourceDialog() {
    }

    public static void show(
            Context context,
            String title,
            String currentSource,
            @Nullable String savedCustomText,
            Runnable onSelectCustom,
            Runnable onSelectDefault) {
        if (context == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        View dialogView = LayoutInflater.from(builder.getContext())
                .inflate(R.layout.dialog_hint_source, null);

        View customRow = dialogView.findViewById(R.id.row_hint_source_custom);
        RadioButton customRadio = dialogView.findViewById(R.id.rb_hint_source_custom);
        TextView customLabel = dialogView.findViewById(R.id.tv_hint_source_custom_label);
        TextView customPreview = dialogView.findViewById(R.id.tv_hint_source_custom_preview);

        View defaultRow = dialogView.findViewById(R.id.row_hint_source_default);
        RadioButton defaultRadio = dialogView.findViewById(R.id.rb_hint_source_default);
        TextView defaultLabel = dialogView.findViewById(R.id.tv_hint_source_default_label);

        customLabel.setText(Const.CUSTOM_HINT_SOURCE);
        defaultLabel.setText(Const.DEFAULT_HINT_SOURCE);

        boolean customSelected = Const.CUSTOM_HINT_SOURCE.equals(currentSource);
        customRadio.setChecked(customSelected);
        defaultRadio.setChecked(!customSelected);

        String preview = formatCustomPreview(savedCustomText);
        if (!preview.isEmpty()) {
            customPreview.setText(preview);
            customPreview.setVisibility(View.VISIBLE);
        } else {
            customPreview.setVisibility(View.GONE);
        }

        AlertDialog dialog = builder
                .setTitle(title)
                .setView(dialogView)
                .create();

        customRow.setOnClickListener(v -> {
            dialog.dismiss();
            if (onSelectCustom != null) {
                onSelectCustom.run();
            }
        });
        defaultRow.setOnClickListener(v -> {
            dialog.dismiss();
            if (onSelectDefault != null) {
                onSelectDefault.run();
            }
        });

        dialog.show();
    }

    /** 去除首尾空白并将换行折叠为单个空格，便于单行预览。 */
    public static String formatCustomPreview(@Nullable String rawText) {
        if (rawText == null) {
            return "";
        }
        return rawText.trim().replaceAll("[\\r\\n]+", " ");
    }
}
