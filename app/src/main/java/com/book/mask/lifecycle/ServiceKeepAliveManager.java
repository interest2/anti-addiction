package com.book.mask.lifecycle;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import com.book.mask.constant.Const;
import com.book.mask.floating.FloatService;

public class ServiceKeepAliveManager {

    private static final String TAG = "ServiceKeepAlive";
    private static final String ACTION_HUAWEI_POWER_MODE_CHANGED =
            "huawei.intent.action.POWER_MODE_CHANGED_ACTION";
    private static final String ACTION_HONOR_POWER_MODE_CHANGED =
            "hihonor.intent.action.POWER_MODE_CHANGED_ACTION";
    private static final String ACTION_MIUI_POWER_SAVE_CHANGED =
            "miui.intent.action.POWER_SAVE_MODE_CHANGED";

    private Context context;
    private Handler handler;
    private BroadcastReceiver screenReceiver;
    private BroadcastReceiver vendorPowerReceiver;
    private ContentObserver powerSettingsObserver;
    private boolean isRegistered = false;
    private boolean isVendorRegistered = false;
    private Runnable periodicCheckRunnable;
    private boolean periodicCheckEnabled = false;

    public interface OnServiceStateListener {
        void onScreenOff();
        void onScreenOn();
        void onScreenUnlocked();
        void onUserPresent();
        void onPowerSaveModeChanged();
        void onSystemTimeChanged();
        void onServiceNeedRestart();
    }

    private OnServiceStateListener listener;

    public ServiceKeepAliveManager(Context context) {
        this.context = context;
        this.handler = new Handler(Looper.getMainLooper());
        initScreenReceiver();
        initVendorPowerReceiver();
    }

    public void setOnServiceStateListener(OnServiceStateListener listener) {
        this.listener = listener;
    }

    public void startKeepAlive() {
        if (!isRegistered) {
            try {
                IntentFilter filter = new IntentFilter();
                filter.addAction(Intent.ACTION_SCREEN_ON);
                filter.addAction(Intent.ACTION_SCREEN_OFF);
                filter.addAction(Intent.ACTION_USER_PRESENT);
                filter.addAction(Intent.ACTION_BOOT_COMPLETED);
                filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
                filter.addAction(Intent.ACTION_TIME_CHANGED);
                filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
                filter.addAction(Intent.ACTION_DATE_CHANGED);

                context.registerReceiver(screenReceiver, filter);
                isRegistered = true;
                Log.d(TAG, "保活机制已启动");
            } catch (Exception e) {
                Log.e(TAG, "启动保活机制失败", e);
            }
        }
        registerVendorPowerListeners();
    }

    public void stopKeepAlive() {
        periodicCheckEnabled = false;
        if (periodicCheckRunnable != null) {
            handler.removeCallbacks(periodicCheckRunnable);
        }
        handler.removeCallbacksAndMessages(null);
        if (isRegistered) {
            try {
                context.unregisterReceiver(screenReceiver);
                isRegistered = false;
                Log.d(TAG, "保活机制已停止");
            } catch (Exception e) {
                Log.e(TAG, "停止保活机制失败", e);
            }
        }
        if (isVendorRegistered) {
            try {
                context.unregisterReceiver(vendorPowerReceiver);
            } catch (Throwable e) {
                Log.w(TAG, "注销厂商省电广播失败", e);
            }
            isVendorRegistered = false;
        }
        if (powerSettingsObserver != null) {
            PowerSaveModeDetector.unregisterSettingsObservers(context, powerSettingsObserver);
            powerSettingsObserver = null;
        }
    }

    private void registerVendorPowerListeners() {
        if (!isVendorRegistered) {
            try {
                IntentFilter vendorFilter = new IntentFilter();
                vendorFilter.addAction(ACTION_HUAWEI_POWER_MODE_CHANGED);
                vendorFilter.addAction(ACTION_HONOR_POWER_MODE_CHANGED);
                vendorFilter.addAction(ACTION_MIUI_POWER_SAVE_CHANGED);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(
                            vendorPowerReceiver, vendorFilter, Context.RECEIVER_EXPORTED);
                } else {
                    context.registerReceiver(vendorPowerReceiver, vendorFilter);
                }
                isVendorRegistered = true;
            } catch (Throwable e) {
                Log.w(TAG, "注册厂商省电广播失败", e);
            }
        }
        if (powerSettingsObserver == null) {
            powerSettingsObserver = PowerSaveModeDetector.registerSettingsObservers(
                    context, handler, this::notifyPowerSaveModeChanged);
        }
    }

    private void initScreenReceiver() {
        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                String action = intent.getAction();
                Log.d(TAG, "收到系统广播: " + action);

                if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                    pausePeriodicCheck();
                    if (listener != null) {
                        listener.onScreenOff();
                    }
                } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    resumePeriodicCheck();
                    if (listener != null) {
                        listener.onScreenOn();
                    }
                } else if (PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(action)) {
                    notifyPowerSaveModeChanged();
                } else if (Intent.ACTION_TIME_CHANGED.equals(action)
                        || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                        || Intent.ACTION_DATE_CHANGED.equals(action)) {
                    if (listener != null) {
                        listener.onSystemTimeChanged();
                    }
                } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                    resumePeriodicCheck();
                    handleUserPresent();
                } else if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
                    handleBootCompleted();
                }
            }
        };
    }

    private void initVendorPowerReceiver() {
        vendorPowerReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null) {
                    Log.d(TAG, "收到厂商省电广播: " + intent.getAction());
                    notifyPowerSaveModeChanged();
                }
            }
        };
    }

    private void notifyPowerSaveModeChanged() {
        if (listener != null) {
            listener.onPowerSaveModeChanged();
        }
    }

    private void handleUserPresent() {
        handler.postDelayed(() -> {
            if (!FloatService.isServiceRunning()) {
                Log.w(TAG, "检测到AccessibilityService未运行，尝试恢复");
                if (listener != null) {
                    listener.onServiceNeedRestart();
                }
            } else {
                if (listener != null) {
                    listener.onUserPresent();
                }
            }
        }, 2000);
    }

    private void handleBootCompleted() {
        handler.postDelayed(() -> {
            if (listener != null) {
                listener.onServiceNeedRestart();
            }
        }, 5000);
    }

    public void startPeriodicCheck() {
        if (periodicCheckRunnable == null) {
            periodicCheckRunnable = new Runnable() {
                @Override
                public void run() {
                    if (!periodicCheckEnabled) {
                        return;
                    }
                    if (!FloatService.isServiceRunning()) {
                        Log.w(TAG, "定期检查发现AccessibilityService未运行");
                        if (listener != null) {
                            listener.onServiceNeedRestart();
                        }
                    }
                    if (periodicCheckEnabled) {
                        handler.postDelayed(this, Const.CHECK_SERVICE_RUNNING_DELAY);
                    }
                }
            };
        }
        periodicCheckEnabled = true;
        if (isDeviceInteractive()) {
            resumePeriodicCheck();
        }
    }

    private void pausePeriodicCheck() {
        if (periodicCheckRunnable != null) {
            handler.removeCallbacks(periodicCheckRunnable);
        }
    }

    private void resumePeriodicCheck() {
        if (!periodicCheckEnabled || periodicCheckRunnable == null) {
            return;
        }
        handler.removeCallbacks(periodicCheckRunnable);
        handler.postDelayed(periodicCheckRunnable, Const.CHECK_SERVICE_RUNNING_DELAY);
    }

    private boolean isDeviceInteractive() {
        try {
            PowerManager powerManager = context.getSystemService(PowerManager.class);
            return powerManager == null || powerManager.isInteractive();
        } catch (Throwable e) {
            return true;
        }
    }
}
