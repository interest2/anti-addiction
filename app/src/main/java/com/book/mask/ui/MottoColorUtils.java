package com.book.mask.ui;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * 座右铭字体颜色纯计算工具（无 Android 依赖，便于单元测试）。
 */
public final class MottoColorUtils {

    private static final int ALPHA_MASK = 0xFF000000;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final double LIGHT_COLOR_THRESHOLD = 180.0;

    private MottoColorUtils() {
    }

    public static int normalizeOpaqueColor(int color) {
        return color | ALPHA_MASK;
    }

    public static String formatHexColor(int color) {
        return String.format(Locale.US, "#%06X", color & RGB_MASK);
    }

    public static String formatHexDigits(int color) {
        return String.format(Locale.US, "%06X", color & RGB_MASK);
    }

    /**
     * 解析十六进制颜色字符串，支持 "#RRGGBB" / "RRGGBB" / "#RGB" / "RGB"。
     * 无法解析时返回 null。
     */
    @Nullable
    public static Integer parseHexColor(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim();
        if (cleaned.startsWith("#")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.length() == 3) {
            if (!isAllHexDigits(cleaned)) {
                return null;
            }
            char r = cleaned.charAt(0);
            char g = cleaned.charAt(1);
            char b = cleaned.charAt(2);
            cleaned = "" + r + r + g + g + b + b;
        } else if (cleaned.length() != 6 || !isAllHexDigits(cleaned)) {
            return null;
        }
        int rgb = Integer.parseInt(cleaned, 16);
        return ALPHA_MASK | rgb;
    }

    public static boolean isLightColor(int color) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        double brightness = 0.299 * r + 0.587 * g + 0.114 * b;
        return brightness >= LIGHT_COLOR_THRESHOLD;
    }

    public static boolean containsColor(int[] presets, int color) {
        if (presets == null) {
            return false;
        }
        int target = normalizeOpaqueColor(color);
        for (int preset : presets) {
            if (normalizeOpaqueColor(preset) == target) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAllHexDigits(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean hex = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!hex) {
                return false;
            }
        }
        return true;
    }
}
