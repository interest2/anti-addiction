package com.book.mask.lifecycle;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.book.mask.floating.FloatService;

public class ServiceKeepAliveManager {

    private static final String TAG = "ServiceKeepAlive";

    private Context context;
    private Handler handler;
    private BroadcastReceiver screenReceiver;
    private PowerSaveModeDetector.Subscription powerSaveSubscription;
    private boolean isRegistered = false;

    public interface OnServiceStateListener {
        void onScreenOff();
        void onScreenOn();
        void onUserPresent();
        void onPowerSaveModeChanged();
        void onSystemTimeChanged();
    }

    private OnServiceStateListener listener;

    public ServiceKeepAliveManager(Context context) {
        this.context = context;
        this.handler = new Handler(Looper.getMainLooper());
        initScreenReceiver();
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
        if (powerSaveSubscription == null) {
            powerSaveSubscription = PowerSaveModeDetector.registerPowerSaveListener(
                    context, handler, this::notifyPowerSaveModeChanged);
        }
    }

    public void stopKeepAlive() {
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
        if (powerSaveSubscription != null) {
            powerSaveSubscription.unregister();
            powerSaveSubscription = null;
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
                    if (listener != null) {
                        listener.onScreenOff();
                    }
                } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    if (listener != null) {
                        listener.onScreenOn();
                    }
                } else if (Intent.ACTION_TIME_CHANGED.equals(action)
                        || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                        || Intent.ACTION_DATE_CHANGED.equals(action)) {
                    if (listener != null) {
                        listener.onSystemTimeChanged();
                    }
                } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                    handleUserPresent();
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
        if (FloatService.isServiceRunning() && listener != null) {
            listener.onUserPresent();
        }
    }
}
