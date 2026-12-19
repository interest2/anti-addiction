package com.book.mask;

import android.app.Application;
import android.os.SystemClock;
import android.util.Log;

import com.book.mask.config.CustomAppManager;
import com.book.mask.network.AppConfigManager;
import com.book.mask.personalize.LegacyDataCleaner;
import com.book.mask.ui.AppThemeManager;
import com.tencent.mmkv.MMKV;

/**
 * 进程级初始化入口，保证 Activity、无障碍服务和壁纸服务共享同一套已加载配置。
 */
public class MaskApplication extends Application {

    private static final String TAG = "MaskApplication";
    private static long processStartElapsedMs;

    @Override
    public void onCreate() {
        processStartElapsedMs = SystemClock.elapsedRealtime();
        super.onCreate();
        AppThemeManager.applyNightMode(this);
        String rootDir = MMKV.initialize(this);
        Log.d(TAG, "MMKV initialized, root: " + rootDir);
        CustomAppManager.initialize(this);
        AppConfigManager.initialize(this);
        LegacyDataCleaner.runOnce(this);
    }

    public static long getProcessStartElapsedMs() {
        return processStartElapsedMs;
    }
}
