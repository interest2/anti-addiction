package com.book.mask.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.RadioGroup;
import android.widget.TextView;

import com.book.mask.R;
import com.book.mask.floating.FloatService;
import com.book.mask.lifecycle.PowerSaveModeDetector;
import com.book.mask.personalize.AppSettingsManager;

/**
 * 像素保活设置与状态弹窗，供「更多」页与「首页可选权限」共用。
 */
public final class SentinelWindowDialog {

    private SentinelWindowDialog() {
    }

    public static void show(Context context) {
        if (context == null) {
            return;
        }
        AppSettingsManager appSettingsManager = new AppSettingsManager(context);
        View dialogView = LayoutInflater.from(context)
                .inflate(R.layout.dialog_sentinel_window, null);
        TextView statusView = dialogView.findViewById(R.id.tv_sentinel_status);
        RadioGroup modeGroup = dialogView.findViewById(R.id.rg_sentinel_mode);

        int currentMode = appSettingsManager.getSentinelWindowMode();
        if (currentMode == AppSettingsManager.SENTINEL_MODE_ALWAYS_SCREEN_ON) {
            modeGroup.check(R.id.rb_sentinel_always);
        } else if (currentMode == AppSettingsManager.SENTINEL_MODE_DISABLED) {
            modeGroup.check(R.id.rb_sentinel_disabled);
        } else {
            modeGroup.check(R.id.rb_sentinel_auto);
        }

        statusView.setText(buildStatusText(context, appSettingsManager));

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.sentinel_window_settings)
                .setView(dialogView)
                .setNegativeButton("关闭", null)
                .create();

        modeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            int newMode = AppSettingsManager.SENTINEL_MODE_AUTO_POWER_SAVE;
            if (checkedId == R.id.rb_sentinel_always) {
                newMode = AppSettingsManager.SENTINEL_MODE_ALWAYS_SCREEN_ON;
            } else if (checkedId == R.id.rb_sentinel_disabled) {
                newMode = AppSettingsManager.SENTINEL_MODE_DISABLED;
            }
            appSettingsManager.setSentinelWindowMode(newMode);
            FloatService.notifySentinelStateRefresh();
            // 哨兵挂载通过主线程 Handler 执行，稍延后一帧刷新弹窗内状态
            statusView.post(() -> {
                if (dialog.isShowing()) {
                    statusView.setText(buildStatusText(context, appSettingsManager));
                }
            });
        });

        dialog.show();
    }

    private static String buildStatusText(Context context, AppSettingsManager appSettingsManager) {
        boolean serviceRunning = FloatService.isServiceRunning();
        boolean overlayAllowed = PermissionStatus.canDrawOverlays(context);
        boolean powerSave = PowerSaveModeDetector.isPowerSaveMode(context);
        boolean mounted = FloatService.isSentinelWindowMounted();
        int mode = appSettingsManager.getSentinelWindowMode();

        String serviceStatus = serviceRunning ? "已连接" : "未连接（需开启无障碍服务）";
        String powerSaveStatus = powerSave ? "已开启" : "未检测到";
        String mountStatus;
        if (!serviceRunning) {
            mountStatus = "未挂载（需开启无障碍服务）";
        } else if (!overlayAllowed) {
            mountStatus = "未挂载（缺少悬浮窗权限）";
        } else if (mounted) {
            mountStatus = "已挂载守护中";
        } else if (mode == AppSettingsManager.SENTINEL_MODE_DISABLED) {
            mountStatus = "已关闭";
        } else {
            mountStatus = "待机中（开启省电模式后自动挂载）";
        }
        return "无障碍服务：" + serviceStatus
                + "\n系统省电模式：" + powerSaveStatus
                + "\n像素保活：" + mountStatus;
    }
}
