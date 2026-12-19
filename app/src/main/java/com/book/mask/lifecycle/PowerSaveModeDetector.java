package com.book.mask.lifecycle;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * 省电模式兼容检测器。
 * <p>
 * 在标准 {@link PowerManager#isPowerSaveMode()} 之上，补充华为 / 荣耀 / 小米等定制 ROM 的
 * 系统设置标志位与系统属性识别，避免部分机型开启省电模式后标准 API 仍返回 false。
 */
public final class PowerSaveModeDetector {

    public static final String ACTION_HUAWEI_POWER_MODE_CHANGED =
            "huawei.intent.action.POWER_MODE_CHANGED_ACTION";
    public static final String ACTION_HONOR_POWER_MODE_CHANGED =
            "hihonor.intent.action.POWER_MODE_CHANGED_ACTION";
    public static final String ACTION_MIUI_POWER_SAVE_CHANGED =
            "miui.intent.action.POWER_SAVE_MODE_CHANGED";

    private static final String TAG = "PowerSaveModeDetector";
    private static final String KEY_HUAWEI_SMART_MODE_STATUS = "SmartModeStatus";
    private static final String KEY_HUAWEI_POWER_SAVE_OPEN = "power_save_mode_open";
    private static final String PROP_HUAWEI_SUPER_POWER_SAVE = "sys.super_power_save";
    private static final String KEY_XIAOMI_POWER_SAVE_OPEN = "POWER_SAVE_MODE_OPEN";
    private static final int HUAWEI_SMART_MODE_POWER_SAVE = 4;

    private PowerSaveModeDetector() {
    }

    /**
     * 判断当前设备是否处于省电模式（含部分定制 ROM 省电 / 超级省电兼容判断）。
     */
    public static boolean isPowerSaveMode(Context context) {
        if (context == null) {
            return false;
        }

        try {
            PowerManager powerManager = context.getSystemService(PowerManager.class);
            if (powerManager != null && powerManager.isPowerSaveMode()) {
                return true;
            }
        } catch (Throwable ignored) {
        }

        String vendor = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        ContentResolver resolver = context.getContentResolver();
        if (resolver == null) {
            return false;
        }

        if (vendor.contains("huawei") || vendor.contains("honor")) {
            return isHuaweiOrHonorPowerSave(resolver);
        }
        if (vendor.contains("xiaomi") || vendor.contains("redmi") || vendor.contains("poco")) {
            return isXiaomiPowerSave(resolver);
        }
        return false;
    }

    /**
     * 为当前厂商注册省电标志位变化监听；部分 ROM 切换省电模式只改 Settings 而不发标准广播。
     */
    public static ContentObserver registerSettingsObservers(
            Context context, Handler handler, Runnable onChanged) {
        if (context == null || onChanged == null) {
            return null;
        }
        ContentResolver resolver = context.getContentResolver();
        if (resolver == null) {
            return null;
        }

        String vendor = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        boolean isHuaweiOrHonor = vendor.contains("huawei") || vendor.contains("honor");
        boolean isXiaomi = vendor.contains("xiaomi")
                || vendor.contains("redmi")
                || vendor.contains("poco");
        if (!isHuaweiOrHonor && !isXiaomi) {
            return null;
        }

        ContentObserver observer = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange) {
                onChanged.run();
            }

            @Override
            public void onChange(boolean selfChange, Uri uri) {
                onChanged.run();
            }
        };

        boolean anyRegistered = false;
        if (isHuaweiOrHonor) {
            anyRegistered |= registerObserver(
                    resolver, Settings.System.getUriFor(KEY_HUAWEI_SMART_MODE_STATUS), observer);
            anyRegistered |= registerObserver(
                    resolver, Settings.Global.getUriFor(KEY_HUAWEI_SMART_MODE_STATUS), observer);
            anyRegistered |= registerObserver(
                    resolver, Settings.System.getUriFor(KEY_HUAWEI_POWER_SAVE_OPEN), observer);
        } else {
            anyRegistered |= registerObserver(
                    resolver, Settings.System.getUriFor(KEY_XIAOMI_POWER_SAVE_OPEN), observer);
        }

        if (!anyRegistered) {
            return null;
        }
        return observer;
    }

    public static void unregisterSettingsObservers(Context context, ContentObserver observer) {
        if (context == null || observer == null) {
            return;
        }
        try {
            ContentResolver resolver = context.getContentResolver();
            if (resolver != null) {
                resolver.unregisterContentObserver(observer);
            }
        } catch (Throwable e) {
            Log.w(TAG, "注销省电模式设置监听失败", e);
        }
    }

    /**
     * 统一注册标准省电广播、厂商省电广播及 Settings 变更监听，返回幂等的取消订阅句柄。
     */
    public static Subscription registerPowerSaveListener(
            Context context, Handler handler, Runnable onChanged) {
        if (context == null || onChanged == null) {
            return Subscription.NO_OP;
        }
        Context appContext = context.getApplicationContext();
        if (appContext == null) {
            appContext = context;
        }

        BroadcastReceiver standardReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                if (intent != null
                        && PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(intent.getAction())) {
                    onChanged.run();
                }
            }
        };
        boolean standardRegistered = false;
        try {
            IntentFilter standardFilter =
                    new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            appContext.registerReceiver(standardReceiver, standardFilter);
            standardRegistered = true;
        } catch (Throwable e) {
            Log.w(TAG, "注册标准省电广播失败", e);
        }

        String vendor = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        boolean isHuaweiOrHonor = vendor.contains("huawei") || vendor.contains("honor");
        boolean isXiaomi = vendor.contains("xiaomi")
                || vendor.contains("redmi")
                || vendor.contains("poco");

        BroadcastReceiver vendorReceiver = null;
        boolean vendorRegistered = false;
        if (isHuaweiOrHonor || isXiaomi) {
            IntentFilter vendorFilter = new IntentFilter();
            if (isHuaweiOrHonor) {
                vendorFilter.addAction(ACTION_HUAWEI_POWER_MODE_CHANGED);
                vendorFilter.addAction(ACTION_HONOR_POWER_MODE_CHANGED);
            }
            if (isXiaomi) {
                vendorFilter.addAction(ACTION_MIUI_POWER_SAVE_CHANGED);
            }
            vendorReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent == null) {
                        return;
                    }
                    String action = intent.getAction();
                    if (ACTION_HUAWEI_POWER_MODE_CHANGED.equals(action)
                            || ACTION_HONOR_POWER_MODE_CHANGED.equals(action)
                            || ACTION_MIUI_POWER_SAVE_CHANGED.equals(action)) {
                        onChanged.run();
                    }
                }
            };
            try {
                ContextCompat.registerReceiver(
                        appContext,
                        vendorReceiver,
                        vendorFilter,
                        ContextCompat.RECEIVER_EXPORTED);
                vendorRegistered = true;
            } catch (Throwable e) {
                Log.w(TAG, "注册厂商省电广播失败", e);
            }
        }

        ContentObserver observer = registerSettingsObservers(appContext, handler, onChanged);
        return new Subscription(
                appContext,
                standardRegistered ? standardReceiver : null,
                vendorRegistered ? vendorReceiver : null,
                observer);
    }

    public static final class Subscription {
        static final Subscription NO_OP = new Subscription(null, null, null, null);

        private final Context context;
        private BroadcastReceiver standardReceiver;
        private BroadcastReceiver vendorReceiver;
        private ContentObserver settingsObserver;

        private Subscription(
                Context context,
                BroadcastReceiver standardReceiver,
                BroadcastReceiver vendorReceiver,
                ContentObserver settingsObserver) {
            this.context = context;
            this.standardReceiver = standardReceiver;
            this.vendorReceiver = vendorReceiver;
            this.settingsObserver = settingsObserver;
        }

        public void unregister() {
            if (context == null) {
                return;
            }
            if (standardReceiver != null) {
                try {
                    context.unregisterReceiver(standardReceiver);
                } catch (Throwable e) {
                    Log.w(TAG, "注销标准省电广播失败", e);
                }
                standardReceiver = null;
            }
            if (vendorReceiver != null) {
                try {
                    context.unregisterReceiver(vendorReceiver);
                } catch (Throwable e) {
                    Log.w(TAG, "注销厂商省电广播失败", e);
                }
                vendorReceiver = null;
            }
            if (settingsObserver != null) {
                unregisterSettingsObservers(context, settingsObserver);
                settingsObserver = null;
            }
        }
    }

    private static boolean registerObserver(
            ContentResolver resolver, Uri uri, ContentObserver observer) {
        if (uri == null) {
            return false;
        }
        try {
            resolver.registerContentObserver(uri, false, observer);
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "注册省电模式设置监听失败: " + uri, e);
            return false;
        }
    }

    private static boolean isHuaweiOrHonorPowerSave(ContentResolver resolver) {
        try {
            if (Settings.System.getInt(resolver, KEY_HUAWEI_SMART_MODE_STATUS, -1)
                    == HUAWEI_SMART_MODE_POWER_SAVE) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (Settings.Global.getInt(resolver, KEY_HUAWEI_SMART_MODE_STATUS, -1)
                    == HUAWEI_SMART_MODE_POWER_SAVE) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (Settings.System.getInt(resolver, KEY_HUAWEI_POWER_SAVE_OPEN, 0) == 1) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return "true".equalsIgnoreCase(getSystemProperty(PROP_HUAWEI_SUPER_POWER_SAVE));
    }

    private static boolean isXiaomiPowerSave(ContentResolver resolver) {
        try {
            return Settings.System.getInt(resolver, KEY_XIAOMI_POWER_SAVE_OPEN, 0) == 1;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String getSystemProperty(String key) {
        try {
            Class<?> systemProperties = Class.forName("android.os.SystemProperties");
            Method getMethod = systemProperties.getMethod("get", String.class);
            Object value = getMethod.invoke(systemProperties, key);
            return value instanceof String ? (String) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
