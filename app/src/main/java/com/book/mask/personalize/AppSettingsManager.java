package com.book.mask.personalize;

import android.content.Context;

import com.book.mask.constant.Const;
import com.book.mask.config.CustomApp;
import com.book.mask.config.CustomAppManager;
import com.google.gson.Gson;
import com.book.mask.config.Share;
import com.tencent.mmkv.MMKV;

import java.util.List;

/**
 * 应用设置管理器
 * 用于管理悬浮窗设置、个人目标等通用配置参数
 */
public class AppSettingsManager {

    // 每个APP独立的悬浮窗警示语来源相关
    static final String KEY_APP_HINT_SOURCE = "app_hint_source_";
    static final String KEY_APP_HINT_CUSTOM = "app_hint_custom_";
    static final String KEY_APP_HINT_GENERATION = "app_hint_generation_";
    static final String KEY_GLOBAL_HINT_SOURCE = "global_hint_source";
    static final String KEY_GLOBAL_HINT_CUSTOM = "global_hint_custom";
    static final String KEY_GLOBAL_HINT_GENERATION = "global_hint_generation";

    // 悬浮窗额外显示日常提醒
    static final String KEY_FLOATING_STRICT_REMINDER = "floating_strict_reminder";
    static final String KEY_FLOATING_STRICT_REMINDER_FONT_SIZE = "floating_strict_reminder_font_size";
    static final String KEY_FLOATING_STRICT_REMINDER_FONT_COLOR = "floating_strict_reminder_font_color";

    // 座右铭默认字号与默认字体颜色（与布局 floating_window_layout.xml 中 tv_strict_reminder 一致）
    public static final int DEFAULT_STRICT_REMINDER_FONT_SIZE = 26;
    public static final int DEFAULT_STRICT_REMINDER_FONT_COLOR = 0xFFF44336;

    // 个人目标标签列表
    private static final String[] MOTIVATION_TAGS = {
            "高考", "考研", "保研", "出国", "校招", "社招", "跳槽", "找工作", "考公务员"
    };

    // 悬浮窗位置默认值（像素）与有效范围
    private static final int DEFAULT_TOP_OFFSET = 130;
    private static final int DEFAULT_BOTTOM_OFFSET = 230;
    public static final int MIN_TOP_OFFSET = 0;
    public static final int MAX_TOP_OFFSET = 300;
    public static final int MIN_BOTTOM_OFFSET = 0;
    public static final int MAX_BOTTOM_OFFSET = 400;
    public static final int MIN_STRICT_REMINDER_FONT_SIZE = 12;
    public static final int MAX_STRICT_REMINDER_FONT_SIZE = 32;

    // 微信延迟屏蔽配置（默认启用，默认 30 秒，预设 20 / 30 / 60 秒，自定义 5-120 秒）
    static final String KEY_WECHAT_BLOCK_DELAY_SECONDS = "wechat_block_delay_seconds";
    static final String KEY_WECHAT_BLOCK_DELAY_ENABLED = "wechat_block_delay_enabled";
    public static final int DEFAULT_WECHAT_BLOCK_DELAY_SECONDS = 30;
    public static final int WECHAT_BLOCK_DELAY_MIN_SECONDS = 5;
    public static final int WECHAT_BLOCK_DELAY_MAX_SECONDS = 120;
    private static final int[] WECHAT_BLOCK_DELAYS_SECONDS = {20, 30, 60};

    // 微信延迟解除屏蔽配置（默认启用，默认 8 秒，预设 5 / 10 / 20 秒，自定义 3-60 秒）
    static final String KEY_WECHAT_UNBLOCK_DELAY_SECONDS = "wechat_unblock_delay_seconds";
    static final String KEY_WECHAT_UNBLOCK_DELAY_ENABLED = "wechat_unblock_delay_enabled";
    public static final int DEFAULT_WECHAT_UNBLOCK_DELAY_SECONDS = 8;
    public static final int WECHAT_UNBLOCK_DELAY_MIN_SECONDS = 3;
    public static final int WECHAT_UNBLOCK_DELAY_MAX_SECONDS = 60;
    private static final int[] WECHAT_UNBLOCK_DELAYS_SECONDS = {5, 10, 20};

    // 临时诊断配置
    private static final String KEY_DOUYIN_FIRST_TEXT_CHECK_DELAY_MS = "douyin_first_text_check_delay_ms";
    public static final int DEFAULT_DOUYIN_FIRST_TEXT_CHECK_DELAY_MS = 100;

    // 个人目标与大模型提醒风格相关
    static final String KEY_MOTIVATION_TAG = "motivation_tag";
    static final String KEY_CUSTOM_MOTIVATION_TAGS = "custom_motivation_tags";
    static final String KEY_TARGET_COMPLETION_DATE = "target_completion_date";
    static final String KEY_REMINDER_STYLE = "reminder_style";
    static final String KEY_REMINDER_CUSTOM_STYLE = "reminder_custom_style";
    static final String KEY_REMINDER_CUSTOM_STYLES = "reminder_custom_styles";
    public static final String DEFAULT_REMINDER_STYLE = "默认";

    // 悬浮窗位置相关
    static final String KEY_FLOATING_TOP_OFFSET = "floating_top_offset";
    static final String KEY_FLOATING_BOTTOM_OFFSET = "floating_bottom_offset";
    static final String KEY_APP_FLOATING_TOP_OFFSET = "app_floating_top_offset_";
    static final String KEY_APP_FLOATING_BOTTOM_OFFSET = "app_floating_bottom_offset_";

    // 首页权限卡片是否折叠隐藏
    static final String KEY_PERMISSION_CARD_COLLAPSED = "permission_card_collapsed";
    // 首页权限卡片内两个「待查看」入口是否已被用户点击过（点击后固定显示为「查看」）
    static final String KEY_OPTIONAL_PERMISSIONS_VIEWED = "optional_permissions_viewed";
    static final String KEY_BACKGROUND_RUN_HINT_VIEWED = "background_run_hint_viewed";

    // 已忽略的远端更新版本号（用于压制「版本更新」红点提示）
    static final String KEY_IGNORED_UPDATE_VERSION = "ignored_update_version";

    // 防冻结哨兵窗模式（0=仅省电模式开启，1=常驻开启[默认]，2=关闭）
    static final String KEY_SENTINEL_WINDOW_MODE = "sentinel_window_mode";
    static final String KEY_SENTINEL_DEFAULT_ALWAYS_MIGRATED = "sentinel_default_always_migrated";
    public static final int SENTINEL_MODE_AUTO_POWER_SAVE = 0;
    public static final int SENTINEL_MODE_ALWAYS_SCREEN_ON = 1;
    public static final int SENTINEL_MODE_DISABLED = 2;

    private MMKV mmkv;

    public AppSettingsManager(Context context) {
        mmkv = SettingsStorage.open();
    }

    public static int[] getWechatBlockDelayOptions() {
        return WECHAT_BLOCK_DELAYS_SECONDS.clone();
    }

    /** 是否启用微信延迟屏蔽，默认启用；关闭后进入微信立即触发弹窗。 */
    public boolean isWechatBlockDelayEnabled() {
        return mmkv.getBoolean(KEY_WECHAT_BLOCK_DELAY_ENABLED, true);
    }

    public void setWechatBlockDelayEnabled(boolean enabled) {
        mmkv.putBoolean(KEY_WECHAT_BLOCK_DELAY_ENABLED, enabled).commit();
    }

    public int getWechatBlockDelaySeconds() {
        int seconds = mmkv.getInt(KEY_WECHAT_BLOCK_DELAY_SECONDS, DEFAULT_WECHAT_BLOCK_DELAY_SECONDS);
        if (seconds >= WECHAT_BLOCK_DELAY_MIN_SECONDS && seconds <= WECHAT_BLOCK_DELAY_MAX_SECONDS) {
            return seconds;
        }
        return DEFAULT_WECHAT_BLOCK_DELAY_SECONDS;
    }

    public void setWechatBlockDelaySeconds(int seconds) {
        int value = (seconds >= WECHAT_BLOCK_DELAY_MIN_SECONDS
                && seconds <= WECHAT_BLOCK_DELAY_MAX_SECONDS)
                ? seconds
                : DEFAULT_WECHAT_BLOCK_DELAY_SECONDS;
        mmkv.putInt(KEY_WECHAT_BLOCK_DELAY_SECONDS, value).commit();
    }

    public static int[] getWechatUnblockDelayOptions() {
        return WECHAT_UNBLOCK_DELAYS_SECONDS.clone();
    }

    /** 是否启用微信延迟解除屏蔽，默认启用；关闭后免答题关闭不延迟。 */
    public boolean isWechatUnblockDelayEnabled() {
        return mmkv.getBoolean(KEY_WECHAT_UNBLOCK_DELAY_ENABLED, true);
    }

    public void setWechatUnblockDelayEnabled(boolean enabled) {
        mmkv.putBoolean(KEY_WECHAT_UNBLOCK_DELAY_ENABLED, enabled).commit();
    }

    public int getWechatUnblockDelaySeconds() {
        int seconds = mmkv.getInt(
                KEY_WECHAT_UNBLOCK_DELAY_SECONDS, DEFAULT_WECHAT_UNBLOCK_DELAY_SECONDS);
        if (seconds >= WECHAT_UNBLOCK_DELAY_MIN_SECONDS
                && seconds <= WECHAT_UNBLOCK_DELAY_MAX_SECONDS) {
            return seconds;
        }
        return DEFAULT_WECHAT_UNBLOCK_DELAY_SECONDS;
    }

    public void setWechatUnblockDelaySeconds(int seconds) {
        int value = (seconds >= WECHAT_UNBLOCK_DELAY_MIN_SECONDS
                && seconds <= WECHAT_UNBLOCK_DELAY_MAX_SECONDS)
                ? seconds
                : DEFAULT_WECHAT_UNBLOCK_DELAY_SECONDS;
        mmkv.putInt(KEY_WECHAT_UNBLOCK_DELAY_SECONDS, value).commit();
    }

    /**
     * 返回当前微信免答题关闭悬浮窗时应延迟的秒数；未启用时返回 0。
     */
    public int getEffectiveWechatUnblockDelaySeconds() {
        return isWechatUnblockDelayEnabled() ? getWechatUnblockDelaySeconds() : 0;
    }

    // ===== 首页权限卡片折叠状态 =====

    /**
     * 设置首页权限卡片是否折叠隐藏
     */
    public void setPermissionCardCollapsed(boolean collapsed) {
        mmkv.putBoolean(KEY_PERMISSION_CARD_COLLAPSED, collapsed).commit();
    }

    /**
     * 获取首页权限卡片是否折叠隐藏（默认展开）
     */
    public boolean isPermissionCardCollapsed() {
        return mmkv.getBoolean(KEY_PERMISSION_CARD_COLLAPSED, false);
    }

    /**
     * 标记首页「可选权限」入口是否已被点击查看过
     */
    public void setOptionalPermissionsViewed(boolean viewed) {
        mmkv.putBoolean(KEY_OPTIONAL_PERMISSIONS_VIEWED, viewed).commit();
    }

    /**
     * 获取首页「可选权限」入口是否已被点击查看过（默认未查看）
     */
    public boolean isOptionalPermissionsViewed() {
        return mmkv.getBoolean(KEY_OPTIONAL_PERMISSIONS_VIEWED, false);
    }

    /**
     * 标记首页「允许后台活动」入口是否已被点击查看过
     */
    public void setBackgroundRunHintViewed(boolean viewed) {
        mmkv.putBoolean(KEY_BACKGROUND_RUN_HINT_VIEWED, viewed).commit();
    }

    /**
     * 获取首页「允许后台活动」入口是否已被点击查看过（默认未查看）
     */
    public boolean isBackgroundRunHintViewed() {
        return mmkv.getBoolean(KEY_BACKGROUND_RUN_HINT_VIEWED, false);
    }

    /**
     * 记录用户已忽略的远端更新版本号
     */
    public void setIgnoredUpdateVersion(String version) {
        String normalized = version == null ? "" : version.trim();
        mmkv.putString(KEY_IGNORED_UPDATE_VERSION, normalized).commit();
    }

    /**
     * 获取用户已忽略的远端更新版本号（未忽略时返回空串）
     */
    public String getIgnoredUpdateVersion() {
        return mmkv.getString(KEY_IGNORED_UPDATE_VERSION, "");
    }

    // ===== 防冻结哨兵窗配置 =====

    /**
     * 获取防冻结哨兵窗运行模式（默认常驻开启）。
     */
    public int getSentinelWindowMode() {
        if (!mmkv.getBoolean(KEY_SENTINEL_DEFAULT_ALWAYS_MIGRATED, false)) {
            int raw = mmkv.getInt(KEY_SENTINEL_WINDOW_MODE, SENTINEL_MODE_ALWAYS_SCREEN_ON);
            if (raw != SENTINEL_MODE_DISABLED) {
                mmkv.putInt(KEY_SENTINEL_WINDOW_MODE, SENTINEL_MODE_ALWAYS_SCREEN_ON);
            }
            mmkv.putBoolean(KEY_SENTINEL_DEFAULT_ALWAYS_MIGRATED, true).commit();
        }
        int mode = mmkv.getInt(KEY_SENTINEL_WINDOW_MODE, SENTINEL_MODE_ALWAYS_SCREEN_ON);
        if (mode == SENTINEL_MODE_AUTO_POWER_SAVE
                || mode == SENTINEL_MODE_ALWAYS_SCREEN_ON
                || mode == SENTINEL_MODE_DISABLED) {
            return mode;
        }
        return SENTINEL_MODE_ALWAYS_SCREEN_ON;
    }

    /**
     * 设置防冻结哨兵窗运行模式。
     */
    public void setSentinelWindowMode(int mode) {
        int validMode = (mode == SENTINEL_MODE_AUTO_POWER_SAVE
                || mode == SENTINEL_MODE_ALWAYS_SCREEN_ON
                || mode == SENTINEL_MODE_DISABLED)
                ? mode
                : SENTINEL_MODE_ALWAYS_SCREEN_ON;
        mmkv.putInt(KEY_SENTINEL_WINDOW_MODE, validMode);
        mmkv.putBoolean(KEY_SENTINEL_DEFAULT_ALWAYS_MIGRATED, true).commit();
    }

    // ===== 悬浮窗警示语来源相关方法 =====

    /**
     * 设置指定APP的悬浮窗警示语来源
     */
    public void setAppHintSource(String packageName, String source) {
        mmkv.putString(KEY_APP_HINT_SOURCE + packageName, source).commit();
        mmkv.putInt(KEY_APP_HINT_GENERATION + packageName, getGlobalHintGeneration()).commit();
        android.util.Log.d("SettingsManager", "设置APP " + packageName + " 悬浮窗警示语来源: " + source);
    }

    /**
     * 获取指定APP的悬浮窗警示语来源
     */
    public String getAppHintSource(String packageName) {
        String key = KEY_APP_HINT_SOURCE + packageName;
        return isAppHintOverrideActive(packageName) && mmkv.contains(key)
                ? mmkv.getString(key, Const.DEFAULT_HINT_SOURCE)
                : getGlobalHintSource();
    }

    /**
     * 设置指定APP的自定义悬浮窗警示语
     */
    public void setAppHintCustomText(String packageName, String customText) {
        mmkv.putString(KEY_APP_HINT_CUSTOM + packageName, customText).commit();
        android.util.Log.d("SettingsManager", "设置APP " + packageName + " 自定义悬浮窗警示语: " + customText);
    }

    /**
     * 获取指定APP的自定义悬浮窗警示语
     */
    public String getAppHintCustomText(String packageName) {
        String key = KEY_APP_HINT_CUSTOM + packageName;
        return isAppHintOverrideActive(packageName) && mmkv.contains(key)
                ? mmkv.getString(key, "")
                : getGlobalHintCustomText();
    }

    /** 每次全局选择都会使之前的每 APP 选择失效；之后单独修改的 APP 可再次覆盖全局值。 */
    public void setGlobalHintSource(String source, String customText) {
        mmkv.putString(KEY_GLOBAL_HINT_SOURCE, source);
        if (customText != null) {
            mmkv.putString(KEY_GLOBAL_HINT_CUSTOM, customText);
        }
        mmkv.putInt(KEY_GLOBAL_HINT_GENERATION, getGlobalHintGeneration() + 1).commit();
    }

    public String getGlobalHintSource() {
        return mmkv.getString(KEY_GLOBAL_HINT_SOURCE, Const.DEFAULT_HINT_SOURCE);
    }

    public String getGlobalHintCustomText() {
        return mmkv.getString(KEY_GLOBAL_HINT_CUSTOM, "");
    }

    private int getGlobalHintGeneration() {
        return mmkv.getInt(KEY_GLOBAL_HINT_GENERATION, 0);
    }

    private boolean isAppHintOverrideActive(String packageName) {
        return mmkv.getInt(KEY_APP_HINT_GENERATION + packageName, 0)
                == getGlobalHintGeneration();
    }

    /**
     * 判断当前是否有任意 APP 的生效警示语来源为「大模型」。
     * 若 APP 列表为空，则回退到全局警示语来源判断。
     */
    public boolean isAnyAppUsingModelHintSource() {
        List<CustomApp> apps = CustomAppManager.getInstance().getAllApps();
        if (apps.isEmpty()) {
            return Const.DEFAULT_HINT_SOURCE.equals(getGlobalHintSource());
        }
        for (CustomApp app : apps) {
            if (app != null && app.getPackageName() != null
                    && Const.DEFAULT_HINT_SOURCE.equals(getAppHintSource(app.getPackageName()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 清除指定APP在本管理器中的所有持久化设置（悬浮窗警示语来源、自定义文字等）
     */
    public void clearAppSettings(String packageName) {
        if (packageName == null) return;
        mmkv.removeValueForKey(KEY_APP_HINT_SOURCE + packageName);
        mmkv.removeValueForKey(KEY_APP_HINT_CUSTOM + packageName);
        mmkv.removeValueForKey(KEY_APP_HINT_GENERATION + packageName);
        mmkv.removeValueForKey(KEY_APP_FLOATING_TOP_OFFSET + packageName);
        mmkv.removeValueForKey(KEY_APP_FLOATING_BOTTOM_OFFSET + packageName);
        android.util.Log.d("SettingsManager", "清除APP在AppSettingsManager中的所有设置: " + packageName);
    }

    /**
     * 把指定APP在本管理器中已显式设置过的每-APP项读入快照（未设置的键保持 null）。
     */
    public void captureInto(AppSettingsSnapshot snapshot, String packageName) {
        if (packageName == null) return;
        String hintSourceKey = KEY_APP_HINT_SOURCE + packageName;
        if (mmkv.contains(hintSourceKey)) {
            snapshot.hintSource = mmkv.getString(hintSourceKey, Const.DEFAULT_HINT_SOURCE);
        }
        String hintCustomKey = KEY_APP_HINT_CUSTOM + packageName;
        if (mmkv.contains(hintCustomKey)) {
            snapshot.hintCustom = mmkv.getString(hintCustomKey, "");
        }
        String hintGenerationKey = KEY_APP_HINT_GENERATION + packageName;
        if (mmkv.contains(hintGenerationKey)) {
            snapshot.hintGeneration = mmkv.getInt(hintGenerationKey, 0);
        }
        String topKey = KEY_APP_FLOATING_TOP_OFFSET + packageName;
        if (mmkv.contains(topKey)) {
            snapshot.floatingTopOffset = mmkv.getInt(topKey, getFloatingTopOffset());
        }
        String bottomKey = KEY_APP_FLOATING_BOTTOM_OFFSET + packageName;
        if (mmkv.contains(bottomKey)) {
            snapshot.floatingBottomOffset = mmkv.getInt(bottomKey, getFloatingBottomOffset());
        }
    }

    /**
     * 从快照恢复指定APP的每-APP项（仅恢复删除前确实设置过的项）。
     */
    public void restoreFrom(AppSettingsSnapshot snapshot, String packageName) {
        if (packageName == null) return;
        if (snapshot.hintSource != null) {
            setAppHintSource(packageName, snapshot.hintSource);
        }
        if (snapshot.hintCustom != null) {
            setAppHintCustomText(packageName, snapshot.hintCustom);
        }
        if (snapshot.hintGeneration != null) {
            mmkv.putInt(KEY_APP_HINT_GENERATION + packageName, snapshot.hintGeneration).commit();
        }
        if (snapshot.floatingTopOffset != null) {
            setAppFloatingTopOffset(packageName, snapshot.floatingTopOffset);
        }
        if (snapshot.floatingBottomOffset != null) {
            setAppFloatingBottomOffset(packageName, snapshot.floatingBottomOffset);
        }
    }

    // ===== 悬浮窗额外显示日常提醒相关方法 =====

    /**
     * 设置悬浮窗额外显示日常提醒文字
     */
    public void setFloatingStrictReminder(String reminder) {
        mmkv.putString(KEY_FLOATING_STRICT_REMINDER, reminder).commit();
        android.util.Log.d("SettingsManager", "设置悬浮窗日常提醒: " + reminder);
    }

    /**
     * 获取悬浮窗额外显示日常提醒文字
     */
    public String getFloatingStrictReminder() {
        return mmkv.getString(KEY_FLOATING_STRICT_REMINDER, "");
    }

    /**
     * 判断用户是否自定义过座右铭文案、字号或颜色；自定义过时保留粗体强调与自选样式。
     */
    public boolean hasCustomStrictReminderStyle() {
        return !getFloatingStrictReminder().isEmpty()
                || mmkv.contains(KEY_FLOATING_STRICT_REMINDER_FONT_SIZE)
                || mmkv.contains(KEY_FLOATING_STRICT_REMINDER_FONT_COLOR);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 设置悬浮窗良好习惯提醒字体大小
     */
    public void setFloatingStrictReminderFontSize(int fontSize) {
        int clamped = clamp(fontSize, MIN_STRICT_REMINDER_FONT_SIZE, MAX_STRICT_REMINDER_FONT_SIZE);
        mmkv.putInt(KEY_FLOATING_STRICT_REMINDER_FONT_SIZE, clamped).commit();
        android.util.Log.d("SettingsManager", "设置悬浮窗良好习惯提醒字体大小: " + clamped);
    }

    /**
     * 获取悬浮窗良好习惯提醒字体大小
     */
    public int getFloatingStrictReminderFontSize() {
        return clamp(
                mmkv.getInt(KEY_FLOATING_STRICT_REMINDER_FONT_SIZE, DEFAULT_STRICT_REMINDER_FONT_SIZE),
                MIN_STRICT_REMINDER_FONT_SIZE,
                MAX_STRICT_REMINDER_FONT_SIZE);
    }

    /**
     * 设置悬浮窗座右铭字体颜色
     */
    public void setFloatingStrictReminderFontColor(int color) {
        mmkv.putInt(KEY_FLOATING_STRICT_REMINDER_FONT_COLOR, color).commit();
        android.util.Log.d("SettingsManager", "设置悬浮窗座右铭字体颜色: " + color);
    }

    /**
     * 获取悬浮窗座右铭字体颜色
     */
    public int getFloatingStrictReminderFontColor() {
        return mmkv.getInt(KEY_FLOATING_STRICT_REMINDER_FONT_COLOR, DEFAULT_STRICT_REMINDER_FONT_COLOR);
    }

    // ===== 个人目标相关方法 =====

    /**
     * 设置个人目标标签
     */
    public void setMotivationTag(String tag) {
        mmkv.putString(KEY_MOTIVATION_TAG, tag).commit();
        Share.MOTIVATE_CHANGE = true;
    }

    /**
     * 获取个人目标标签
     */
    public String getMotivationTag() {
        return mmkv.getString(KEY_MOTIVATION_TAG, Const.TARGET_TO_BE_SET);
    }

    /**
     * 设置目标完成日期
     */
    public void setTargetCompletionDate(String date) {
        mmkv.putString(KEY_TARGET_COMPLETION_DATE, date).commit();
        Share.MOTIVATE_CHANGE = true;
    }

    /**
     * 获取目标完成日期
     */
    public String getTargetCompletionDate() {
        return mmkv.getString(KEY_TARGET_COMPLETION_DATE, Const.TARGET_TO_BE_SET);
    }

    public void setReminderStyle(String style) {
        mmkv.putString(KEY_REMINDER_STYLE, style).commit();
    }

    public String getReminderStyle() {
        String style = mmkv.getString(KEY_REMINDER_STYLE, DEFAULT_REMINDER_STYLE);
        return style == null || style.isEmpty() ? DEFAULT_REMINDER_STYLE : style;
    }

    public void setReminderCustomStyle(String style) {
        mmkv.putString(KEY_REMINDER_CUSTOM_STYLE, style).commit();
    }

    public String getReminderCustomStyle() {
        return mmkv.getString(KEY_REMINDER_CUSTOM_STYLE, "");
    }

    public String[] getCustomReminderStyles() {
        java.util.List<String> styles = new java.util.ArrayList<>();
        try {
            String storedStyles = mmkv.getString(KEY_REMINDER_CUSTOM_STYLES, "[]");
            String[] customStyles = new Gson().fromJson(storedStyles, String[].class);
            if (customStyles != null) {
                for (String style : customStyles) {
                    if (style != null && !style.isEmpty() && !styles.contains(style)) {
                        styles.add(style);
                    }
                }
            }
        } catch (Exception e) {
            android.util.Log.w("SettingsManager", "解析自定义警示语风格列表失败", e);
        }

        String currentStyle = getReminderCustomStyle();
        if (!currentStyle.isEmpty() && !styles.contains(currentStyle)) {
            styles.add(currentStyle);
        }
        return styles.toArray(new String[0]);
    }

    public void addCustomReminderStyle(String style) {
        if (style == null || style.isEmpty()) {
            return;
        }
        java.util.List<String> styles = new java.util.ArrayList<>(
                java.util.Arrays.asList(getCustomReminderStyles()));
        if (!styles.contains(style)) {
            styles.add(style);
            mmkv.putString(KEY_REMINDER_CUSTOM_STYLES, new Gson().toJson(styles)).commit();
        }
    }

    public void removeCustomReminderStyle(String style) {
        java.util.List<String> styles = new java.util.ArrayList<>(
                java.util.Arrays.asList(getCustomReminderStyles()));
        if (styles.remove(style)) {
            mmkv.putString(KEY_REMINDER_CUSTOM_STYLES, new Gson().toJson(styles)).commit();
        }
        if (style.equals(getReminderCustomStyle())) {
            setReminderCustomStyle("");
            setReminderStyle(DEFAULT_REMINDER_STYLE);
        }
    }

    /**
     * 获取可选的个人目标标签列表。
     */
    public String[] getAvailableTags() {
        java.util.List<String> tags = new java.util.ArrayList<>(java.util.Arrays.asList(MOTIVATION_TAGS));
        for (String tag : getCustomMotivationTags()) {
            if (!tags.contains(tag)) {
                tags.add(tag);
            }
        }

        // 兼容旧备份：它只保存当时选中的目标，没有单独的自定义目标列表。
        String currentTag = getMotivationTag();
        if (!Const.TARGET_TO_BE_SET.equals(currentTag)
                && !isPredefinedMotivationTag(currentTag)
                && !tags.contains(currentTag)) {
            tags.add(currentTag);
        }
        return tags.toArray(new String[0]);
    }

    /**
     * 保存新的自定义个人目标标签。
     */
    public void addCustomMotivationTag(String tag) {
        if (tag == null || tag.isEmpty() || isPredefinedMotivationTag(tag)) {
            return;
        }
        java.util.List<String> customTags = getCustomMotivationTags();
        if (!customTags.contains(tag)) {
            customTags.add(tag);
            saveCustomMotivationTags(customTags);
        }
    }

    /**
     * 删除指定的自定义个人目标标签。
     */
    public void removeCustomMotivationTag(String tag) {
        java.util.List<String> customTags = getCustomMotivationTags();
        if (customTags.remove(tag)) {
            saveCustomMotivationTags(customTags);
        }
        if (tag.equals(getMotivationTag())) {
            setMotivationTag(Const.TARGET_TO_BE_SET);
        }
    }

    private java.util.List<String> getCustomMotivationTags() {
        java.util.List<String> tags = new java.util.ArrayList<>();
        try {
            String storedTags = mmkv.getString(KEY_CUSTOM_MOTIVATION_TAGS, "[]");
            String[] customTags = new Gson().fromJson(storedTags, String[].class);
            if (customTags != null) {
                for (String tag : customTags) {
                    if (tag != null && !tag.isEmpty() && !isPredefinedMotivationTag(tag)
                            && !tags.contains(tag)) {
                        tags.add(tag);
                    }
                }
            }
        } catch (Exception e) {
            android.util.Log.w("SettingsManager", "解析自定义目标列表失败", e);
        }
        return tags;
    }

    private void saveCustomMotivationTags(java.util.List<String> tags) {
        mmkv.putString(KEY_CUSTOM_MOTIVATION_TAGS, new Gson().toJson(tags)).commit();
    }

    public static boolean isPredefinedMotivationTag(String tag) {
        return java.util.Arrays.asList(MOTIVATION_TAGS).contains(tag);
    }

    // ===== 临时诊断配置 =====

    public void setDouyinFirstTextCheckDelayMs(int delayMs) {
        mmkv.putInt(KEY_DOUYIN_FIRST_TEXT_CHECK_DELAY_MS, delayMs).commit();
    }

    public int getDouyinFirstTextCheckDelayMs() {
        return mmkv.getInt(KEY_DOUYIN_FIRST_TEXT_CHECK_DELAY_MS,
                DEFAULT_DOUYIN_FIRST_TEXT_CHECK_DELAY_MS);
    }

    // ===== 悬浮窗位置相关方法 =====

    /**
     * 设置悬浮窗上边缘距离顶部的距离
     */
    public void setFloatingTopOffset(int offset) {
        mmkv.putInt(KEY_FLOATING_TOP_OFFSET, clamp(offset, MIN_TOP_OFFSET, MAX_TOP_OFFSET)).commit();
    }

    /**
     * 获取悬浮窗上边缘距离顶部的距离
     */
    public int getFloatingTopOffset() {
        return clamp(
                mmkv.getInt(KEY_FLOATING_TOP_OFFSET, DEFAULT_TOP_OFFSET),
                MIN_TOP_OFFSET,
                MAX_TOP_OFFSET);
    }

    /**
     * 设置悬浮窗下边缘距离底部的距离
     */
    public void setFloatingBottomOffset(int offset) {
        mmkv.putInt(KEY_FLOATING_BOTTOM_OFFSET, clamp(offset, MIN_BOTTOM_OFFSET, MAX_BOTTOM_OFFSET)).commit();
    }

    /**
     * 获取悬浮窗下边缘距离底部的距离
     */
    public int getFloatingBottomOffset() {
        return clamp(
                mmkv.getInt(KEY_FLOATING_BOTTOM_OFFSET, DEFAULT_BOTTOM_OFFSET),
                MIN_BOTTOM_OFFSET,
                MAX_BOTTOM_OFFSET);
    }

    /**
     * 设置指定APP的悬浮窗上边缘距离。
     */
    public void setAppFloatingTopOffset(String packageName, int offset) {
        mmkv.putInt(
                KEY_APP_FLOATING_TOP_OFFSET + packageName,
                clamp(offset, MIN_TOP_OFFSET, MAX_TOP_OFFSET)).commit();
    }

    /**
     * 获取指定APP的悬浮窗上边缘距离，未单独设置时使用全局默认设置。
     */
    public int getAppFloatingTopOffset(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return getFloatingTopOffset();
        }
        return clamp(
                mmkv.getInt(KEY_APP_FLOATING_TOP_OFFSET + packageName, getFloatingTopOffset()),
                MIN_TOP_OFFSET,
                MAX_TOP_OFFSET);
    }

    /**
     * 设置指定APP的悬浮窗下边缘距离。
     */
    public void setAppFloatingBottomOffset(String packageName, int offset) {
        mmkv.putInt(
                KEY_APP_FLOATING_BOTTOM_OFFSET + packageName,
                clamp(offset, MIN_BOTTOM_OFFSET, MAX_BOTTOM_OFFSET)).commit();
    }

    /**
     * 获取指定APP的悬浮窗下边缘距离，未单独设置时使用全局默认设置。
     */
    public int getAppFloatingBottomOffset(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return getFloatingBottomOffset();
        }
        return clamp(
                mmkv.getInt(KEY_APP_FLOATING_BOTTOM_OFFSET + packageName, getFloatingBottomOffset()),
                MIN_BOTTOM_OFFSET,
                MAX_BOTTOM_OFFSET);
    }

}
