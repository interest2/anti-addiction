package com.book.mask.floating;

import android.app.AlertDialog;
import android.content.Context;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import com.book.mask.config.ChallengeType;
import com.book.mask.personalize.ChallengeSettingsManager;
import com.book.mask.ui.DialogHeaderHelper;
import com.book.mask.ui.PermissionStatus;

/**
 * 悬浮窗警示语区左上角双击手势：弹出题型快捷切换弹窗。
 * 只切换题型本身，不涉及难度等细节的修改；细节沿用对应题型此前已设置过的状态。
 */
final class ChallengeTypeQuickSwitchDialog {

    /** 角落命中区域边长，只在警示语区左上角这块区域内响应双击，避免误触。 */
    private static final int CORNER_HIT_SIZE_DP = 56;

    private static AlertDialog activeDialog;

    private ChallengeTypeQuickSwitchDialog() {
    }

    /** 在警示语区 View 上安装角落双击手势；floatingView 每次重新 inflate 都需重新调用。 */
    static void attach(Context context, View topInfoLayout) {
        float cornerPx = CORNER_HIT_SIZE_DP * topInfoLayout.getResources().getDisplayMetrics().density;

        GestureDetector detector = new GestureDetector(
                context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                showDialog(context);
                return true;
            }
        });

        boolean[] cornerGestureActive = {false};
        topInfoLayout.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                cornerGestureActive[0] = event.getX() <= cornerPx && event.getY() <= cornerPx;
            }
            if (!cornerGestureActive[0]) {
                return false;
            }
            detector.onTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                cornerGestureActive[0] = false;
            }
            return true;
        });
    }

    /** 悬浮窗隐藏或暂停时收起弹窗，避免离开目标 APP 后弹窗孤悬在别的界面上。 */
    static void dismissIfShowing() {
        if (activeDialog != null) {
            try {
                if (activeDialog.isShowing()) {
                    activeDialog.dismiss();
                }
            } catch (RuntimeException ignored) {
            }
        }
        activeDialog = null;
    }

    private static void showDialog(Context context) {
        dismissIfShowing();
        if (!PermissionStatus.canDrawOverlays(context)) {
            return;
        }

        ChallengeSettingsManager settings = new ChallengeSettingsManager(context);
        ChallengeType[] options = ChallengeType.values();
        ChallengeType currentType = settings.getChallengeType();

        String[] labels = new String[options.length];
        int checkedIndex = -1;
        for (int i = 0; i < options.length; i++) {
            labels[i] = options[i].getDisplayName();
            if (options[i] == currentType) {
                checkedIndex = i;
            }
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setSingleChoiceItems(labels, checkedIndex, (d, which) -> {
                    d.dismiss();
                    applySelection(context, settings, options[which]);
                })
                .setNegativeButton("取消", null);
        AlertDialog dialog = DialogHeaderHelper.createClosable(builder, "切换题型");
        dialog.setOnDismissListener(d -> {
            if (activeDialog == d) {
                activeDialog = null;
            }
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setType(FloatHelper.getOverlayWindowType());
        }
        try {
            activeDialog = dialog;
            dialog.show();
        } catch (RuntimeException e) {
            activeDialog = null;
            Log.w("QuickSwitchDialog", "显示题型切换弹窗失败", e);
        }
    }

    /** 仅持久化题型，不弹难度设置。 */
    private static void applySelection(
            Context context, ChallengeSettingsManager settings, ChallengeType selected) {
        settings.setChallengeType(selected);
        Toast.makeText(
                context.getApplicationContext(),
                "已切换为" + selected.getDisplayName(),
                Toast.LENGTH_SHORT
        ).show();
    }
}
