package com.book.mask.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;

import androidx.appcompat.app.AppCompatDelegate;

import com.book.mask.R;
import com.book.mask.lifecycle.PowerSaveModeDetector;

/**
 * 统一主题调度器：
 * 省电模式开启时自动切入深色主题（兼容华为 / 荣耀 / 小米等定制 ROM），
 * 退出省电模式时恢复跟随系统深浅色。
 */
public final class AppThemeManager {

    private static final int MOTTO_COLOR_DEFAULT_INK = 0xFF5C5852;
    private static final int MOTTO_COLOR_DEFAULT_INK_DARK_ADAPTED = 0xFF9AA2AE;
    private static final int MOTTO_COLOR_BLACK = 0xFF000000;
    private static final int MOTTO_COLOR_BLACK_DARK_ADAPTED = 0xFFE8EAED;
    private static final int MOTTO_COLOR_INDIGO = 0xFF3F51B5;
    private static final int MOTTO_COLOR_INDIGO_DARK_ADAPTED = 0xFF7986CB;

    private AppThemeManager() {
    }

    public static int resolveNightMode(Context context) {
        return PowerSaveModeDetector.isPowerSaveMode(context)
                ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    /**
     * 按当前省电状态应用全局 NightMode；仅在目标模式发生变化时更新，避免重复触发 Activity 重建。
     *
     * @return 是否实际切换了 NightMode
     */
    public static boolean applyNightMode(Context context) {
        if (context == null) {
            return false;
        }
        int targetMode = resolveNightMode(context);
        if (AppCompatDelegate.getDefaultNightMode() == targetMode) {
            return false;
        }
        AppCompatDelegate.setDefaultNightMode(targetMode);
        return true;
    }

    public static boolean isDarkThemeActive(Context context) {
        if (context == null) {
            return false;
        }
        if (PowerSaveModeDetector.isPowerSaveMode(context)) {
            return true;
        }
        int nightMask = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return nightMask == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * 为非 AppCompatActivity 上下文（如悬浮窗 WindowContext）包装实时匹配深浅色的 Context。
     */
    public static Context wrapThemedContext(Context base) {
        if (base == null) {
            return null;
        }
        boolean dark = isDarkThemeActive(base);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        int targetNightBits = dark
                ? Configuration.UI_MODE_NIGHT_YES
                : Configuration.UI_MODE_NIGHT_NO;
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | targetNightBits;
        Context configContext = base.createConfigurationContext(config);
        return new ContextThemeWrapper(configContext, R.style.Theme_Basic);
    }

    /**
     * 深色模式下仅在渲染层把过暗的座右铭预设色映射为高可读浅色，不改动持久化原始值。
     */
    public static int adaptMottoColorForTheme(Context context, int rawColor) {
        return adaptMottoColor(isDarkThemeActive(context), rawColor);
    }

    /**
     * 纯计算重载：按深浅色状态适配过暗座右铭预设色（无 Android 依赖，便于单元测试）。
     */
    public static int adaptMottoColor(boolean darkTheme, int rawColor) {
        if (!darkTheme) {
            return rawColor;
        }
        if (rawColor == MOTTO_COLOR_DEFAULT_INK) {
            return MOTTO_COLOR_DEFAULT_INK_DARK_ADAPTED;
        }
        if (rawColor == MOTTO_COLOR_BLACK) {
            return MOTTO_COLOR_BLACK_DARK_ADAPTED;
        }
        if (rawColor == MOTTO_COLOR_INDIGO) {
            return MOTTO_COLOR_INDIGO_DARK_ADAPTED;
        }
        return rawColor;
    }
}
