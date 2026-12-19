package com.book.mask.personalize;

import android.content.Context;
import android.util.Log;

import com.book.mask.config.CustomApp;
import com.book.mask.config.Share;
import com.book.mask.util.DateUtils;
import com.tencent.mmkv.MMKV;

import java.util.Calendar;
import java.util.List;

/**
 * 解禁时长和严格版/宽松版管理器
 * 用于管理应用的时间间隔设置和宽松版关闭次数统计
 */
public class RelaxManager {
    private static final String TAG = "RelaxManager";
    private static final int EIGHT_PM_HOUR = 20;
    private static final long CLOCK_ROLLBACK_TOLERANCE_MS = 5_000L;
    public static final int MIN_VALID_INTERVAL_SECONDS = 30;
    public static final int MAX_VALID_INTERVAL_SECONDS = 1800;

    // 每个APP独立的设置键名前缀
    private static final String KEY_DEFAULT_SHOW_INTERVAL = "default_show_interval";
    static final String KEY_SHOW_INTERVAL = "app_show_interval_";
    private static final String KEY_RELAXED_CLOSE_COUNT = "app_relaxed_close_count_";
    private static final String KEY_LAST_RELAXED_CLOSE_DATE = "app_last_relaxed_close_date_";
    private static final String KEY_EIGHT_PM_CAP_DATE = "app_eight_pm_cap_date_";
    private static final String KEY_EIGHT_PM_CAP_LIMIT = "app_eight_pm_cap_limit_";
    private static final String KEY_LAST_CLOSE_TIME = "app_last_close_time_";
    private static final String KEY_LAST_CLOSE_INTERVAL = "app_last_close_interval_";
    private static final String KEY_LAST_CLOSE_RESET_RELAXED = "app_last_close_reset_relaxed_";
    static final String KEY_APP_MONITORING_ENABLED = "app_monitoring_enabled_";

    // 严格版、宽松版的各选项
    private static final int[] strictIntervalArray = {60, 120};
    private static final int[] relaxedIntervalArray = {600, 1200, 1800};
//    private static final int[] strictIntervalArray = {3, 6, 12};
//    private static final int[] relaxedIntervalArray = {20, 30, 40};
    private MMKV mmkv;
    private final ScheduleManager scheduleManager;

    public RelaxManager(Context context) {
        mmkv = SettingsStorage.open();
        scheduleManager = new ScheduleManager(context);
    }

    // 时间格式化器
    /**
     * 格式化时间戳为可读格式
     */
    private static String formatTime(long timestamp) {
        return DateUtils.formatTime(timestamp);
    }

    /**
     * 获取严格版可选的时间间隔列表
     */
    public static int[] getStrictIntervals() {
        return strictIntervalArray;
    }
    
    /**
     * 获取宽松版可选的时间间隔列表
     */
    public static int[] getRelaxedIntervals() {
        return relaxedIntervalArray;
    }
    
    /**
     * 获取严格版的最大时间间隔
     */
    public static int getMaxStrictInterval() {
        return strictIntervalArray[strictIntervalArray.length - 1];
    }
    
    /**
     * 获取时间间隔的显示文本
     */
    public static String getIntervalDisplayText(int seconds) {
        if (seconds < 60) {
            return seconds + " 秒";
        } else {
            return (seconds / 60) + " 分钟";
        }
    }
    
    // ===== 多APP独立设置相关方法 =====
    private static int sanitizeIntervalSeconds(int seconds) {
        return (seconds >= MIN_VALID_INTERVAL_SECONDS && seconds <= MAX_VALID_INTERVAL_SECONDS)
                ? seconds
                : getMaxStrictInterval();
    }

    /**
     * 兜底的间隔（秒），当 currentActiveApp 为空时触发
     */
    public int getDefaultInterval() {
        return sanitizeIntervalSeconds(
                mmkv.getInt(KEY_DEFAULT_SHOW_INTERVAL, getMaxStrictInterval()));
    }

    /**
     * 获取指定APP的自动显示间隔（秒）
     */
    public int getAppInterval(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return getMaxStrictInterval();
        }
        settlePendingStrictResetIfExpired(app);
        String key = KEY_SHOW_INTERVAL + app.getPackageName();
        return sanitizeIntervalSeconds(mmkv.getInt(key, getMaxStrictInterval()));
    }

    /**
     * 设置指定APP的自动显示间隔（秒）
     */
    public void setAppInterval(CustomApp app, int seconds) {
        String packageName = app == null ? null : app.getPackageName();
        if (packageName == null) return;

        int sanitizedSeconds = sanitizeIntervalSeconds(seconds);
        String key = KEY_SHOW_INTERVAL + packageName;
        mmkv.putInt(key, sanitizedSeconds)
            .putBoolean(KEY_LAST_CLOSE_RESET_RELAXED + packageName, false)
            .commit();

        android.util.Log.d("SettingsManager", "APP " + packageName + " 设置时间间隔为: " + sanitizedSeconds + "秒");
        android.util.Log.d("SettingsManager", "  新设置将在下次关闭悬浮窗后生效");
    }
    
    /**
     * 获取指定APP的自动显示间隔（毫秒）
     */
    public long getAppIntervalMillis(CustomApp app) {
        return getAppInterval(app) * 1000L;
    }

    /**
     * 计算指定 APP 当前实际生效的解禁时长（秒）。
     * 处于宽松版但今日宽松次数已用完时，宽松档不可用，实际回退到严格档最长时长；
     * 其余情况等同 {@link #getAppInterval(CustomApp)}（保留用户原配置单次时长，不做短时段时长钳位）。
     */
    public int getEffectiveAppInterval(CustomApp app) {
        int interval = getAppInterval(app);
        if (isAppRelaxedMode(app)
                && getAppRelaxedCloseCount(app) >= getEffectiveRelaxedLimitCount(app)) {
            return getMaxStrictInterval();
        }
        return interval;
    }

    /**
     * 当前是否处于时段模式且当日有效管控总时长 ≤ 4 小时（此时单 APP 宽松次数临时上限为 1 次）。
     */
    public boolean isShortScheduleClampedToday() {
        return scheduleManager.isShortScheduleActiveToday();
    }

    /**
     * 计算指定 APP 今日实际生效的宽松次数上限（不改写用户持久化的原配置）。
     * 叠加两项规则：短时段日（1..240 分钟）钳位为最多 1 次；20:00 后按非破坏性结算上限收敛。
     */
    public int getEffectiveRelaxedLimitCount(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return 1;
        }
        int baseLimit = CustomApp.clampRelaxedLimitCount(app.getRelaxedLimitCount());
        if (isShortScheduleClampedToday()) {
            baseLimit = Math.min(baseLimit, 1);
        }
        if (isAfterEightPm(System.currentTimeMillis())) {
            int capLimit = ensureEightPmCapSettled(app, baseLimit);
            baseLimit = Math.min(baseLimit, capLimit);
        }
        return Math.max(0, baseLimit);
    }

    /**
     * 计算指定 APP 今日剩余的宽松次数（基于有效上限扣除今日已用次数）。
     */
    public int getEffectiveRelaxedRemainingCount(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return 0;
        }
        int limit = getEffectiveRelaxedLimitCount(app);
        int used = getAppRelaxedCloseCount(app);
        return Math.max(0, limit - used);
    }

    /**
     * 在 20:00 后为所有 APP 执行非破坏性上限收敛结算。
     *
     * @return 是否有任意 APP 本次新写入了 20:00 上限记录
     */
    public boolean settleAfterEightPmForAllApps(List<CustomApp> apps) {
        if (apps == null || !isAfterEightPm(System.currentTimeMillis())) {
            return false;
        }
        boolean anyChanged = false;
        String today = DateUtils.getCurrentDate();
        for (CustomApp app : apps) {
            if (app == null || app.getPackageName() == null) {
                continue;
            }
            String capDateKey = KEY_EIGHT_PM_CAP_DATE + app.getPackageName();
            if (today.equals(mmkv.getString(capDateKey, ""))) {
                continue;
            }
            int baseLimit = CustomApp.clampRelaxedLimitCount(app.getRelaxedLimitCount());
            if (isShortScheduleClampedToday()) {
                baseLimit = Math.min(baseLimit, 1);
            }
            int beforeRemaining = Math.max(0, baseLimit - getAppRelaxedCloseCount(app));
            ensureEightPmCapSettled(app, baseLimit);
            if (beforeRemaining > 1) {
                anyChanged = true;
            }
        }
        return anyChanged;
    }

    private int ensureEightPmCapSettled(CustomApp app, int currentBaseLimit) {
        String pkg = app.getPackageName();
        String today = DateUtils.getCurrentDate();
        String capDateKey = KEY_EIGHT_PM_CAP_DATE + pkg;
        String capLimitKey = KEY_EIGHT_PM_CAP_LIMIT + pkg;
        if (today.equals(mmkv.getString(capDateKey, ""))) {
            return mmkv.getInt(capLimitKey, currentBaseLimit);
        }
        int used = getAppRelaxedCloseCount(app);
        int remaining = Math.max(0, currentBaseLimit - used);
        // 若 20:00 时剩余超过 1 次，将今日上限非破坏性地压至 used + 1（使剩余正好为 1）；否则保持原上限
        int settledCap = remaining > 1 ? (used + 1) : currentBaseLimit;
        mmkv.putString(capDateKey, today)
                .putInt(capLimitKey, settledCap)
                .commit();
        return settledCap;
    }

    private static boolean isAfterEightPm(long nowMillis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(nowMillis);
        return cal.get(Calendar.HOUR_OF_DAY) >= EIGHT_PM_HOUR;
    }

    /**
     * 判断某个解禁时长是否属于宽松档。
     * 按「超过严格档最长时长」判定而非按选项数组逐项匹配：选项列表调整（如去掉 15 分钟）后，
     * 历史已保存的旧宽松时长仍能被正确识别为宽松档，不会被误判成严格版。
     */
    private static boolean isRelaxedInterval(int seconds) {
        return seconds > getMaxStrictInterval();
    }

    /**
     * 判断指定APP当前是否是宽松版
     */
    public boolean isAppRelaxedMode(CustomApp app) {
        return isRelaxedInterval(getAppInterval(app));
    }

    /**
     * 判断指定APP上次关闭时是否是宽松版
     */
    public boolean isLastRelaxedMode(int lastInterval) {
        return isRelaxedInterval(lastInterval);
    }

    /**
     * 增加指定APP的宽松版关闭次数，并处理每日重置
     */
    public void incrementAppRelaxedCloseCount(CustomApp app) {
        String packageName = app.getPackageName();
        if (packageName == null) return;
        
        String currentDate = DateUtils.getCurrentDate();
        String countKey = KEY_RELAXED_CLOSE_COUNT + packageName;
        String dateKey = KEY_LAST_RELAXED_CLOSE_DATE + packageName;
        String lastDate = mmkv.getString(dateKey, "");
        
        int count = mmkv.getInt(countKey, 0);

        if (currentDate.equals(lastDate)) {
            // 是同一天，计数+1
            count++;
        } else {
            // 是新的一天，重置为1
            count = 1;
        }

        mmkv.putInt(countKey, count)
             .putString(dateKey, currentDate)
             .commit();
        
        android.util.Log.d("SettingsManager", "APP " + packageName + " 宽松版关闭次数增加. 当前次数: " + count + " 日期: " + currentDate);
    }
    
    /**
     * 获取指定APP今天的宽松版关闭次数
     */
    public int getAppRelaxedCloseCount(CustomApp app) {
        String currentDate = DateUtils.getCurrentDate();
        String countKey = KEY_RELAXED_CLOSE_COUNT + app.getPackageName();
        String dateKey = KEY_LAST_RELAXED_CLOSE_DATE + app.getPackageName();
        String lastDate = mmkv.getString(dateKey, "");
        
        if (currentDate.equals(lastDate)) {
            return mmkv.getInt(countKey, 0);
        }
        
        // 如果不是同一天，返回0
        return 0;
    }
    
    /**
     * 设置指定APP的宽松版关闭次数
     */
    public void setAppRelaxedCloseCount(CustomApp app, int count) {
        String currentDate = DateUtils.getCurrentDate();
        String countKey = KEY_RELAXED_CLOSE_COUNT + app.getPackageName();
        String dateKey = KEY_LAST_RELAXED_CLOSE_DATE + app.getPackageName();
        mmkv.putInt(countKey, count)
             .putString(dateKey, currentDate)
             .commit();
    }
    
    /**
     * 记录指定APP的悬浮窗关闭时间和使用的时间间隔
     */
    public void recordAppCloseTime(CustomApp app, int intervalSeconds) {
        recordAppCloseTime(app, intervalSeconds, false);
    }

    /**
     * 记录指定APP的悬浮窗关闭时间、使用的时间间隔及到期后是否需要切回严格档最长时长。
     */
    public void recordAppCloseTime(CustomApp app, int intervalSeconds, boolean resetRelaxedOnExpire) {
        Log.d(TAG, "recordAppCloseTime:" + intervalSeconds);
        String packageName = app == null ? null : app.getPackageName();
        if (packageName == null) return;

        settlePendingStrictResetIfExpired(app);
        String timeKey = KEY_LAST_CLOSE_TIME + packageName;
        String intervalKey = KEY_LAST_CLOSE_INTERVAL + packageName;
        String resetRelaxedKey = KEY_LAST_CLOSE_RESET_RELAXED + packageName;
        long currentTime = System.currentTimeMillis();
        /* 这里是分别对 2 个 key 进行设置 */
        mmkv.putLong(timeKey, currentTime)
            .putInt(intervalKey, intervalSeconds)
            .putBoolean(resetRelaxedKey, resetRelaxedOnExpire && isRelaxedInterval(intervalSeconds))
            .commit();
        android.util.Log.d("SettingsManager", "记录APP " + packageName + " 关闭时间: " + formatTime(currentTime) + ", 使用间隔: " + intervalSeconds + "秒");
    }

    /**
     * 若上次普通宽松解禁已到期，但因进程重建或休眠错过了内存定时器，则在此补齐“切回严格档最长时长”。
     */
    public boolean settlePendingStrictResetIfExpired(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return false;
        }
        if (getRecordedRemainingTime(app) > 0) {
            return false;
        }
        String packageName = app.getPackageName();
        String resetRelaxedKey = KEY_LAST_CLOSE_RESET_RELAXED + packageName;
        if (!mmkv.getBoolean(resetRelaxedKey, false)) {
            return false;
        }
        mmkv.putBoolean(resetRelaxedKey, false).commit();
        int storedInterval = mmkv.getInt(KEY_SHOW_INTERVAL + packageName, getMaxStrictInterval());
        if (isRelaxedInterval(storedInterval)) {
            setAppInterval(app, getMaxStrictInterval());
            return true;
        }
        return false;
    }
    
    /**
     * 获取指定APP的上次关闭时间
     */
    public long getAppLastCloseTime(CustomApp app) {
        String key = KEY_LAST_CLOSE_TIME + app.getPackageName();
        return mmkv.getLong(key, 0);
    }

    /**
     * 获取指定APP上次关闭时使用的时间间隔（秒）
     */
    public int getAppLastCloseInterval(CustomApp app) {
        String key = KEY_LAST_CLOSE_INTERVAL + app.getPackageName();
        return sanitizeIntervalSeconds(mmkv.getInt(key, getMaxStrictInterval()));
    }

    /**
     * 计算指定APP的剩余可用时间（毫秒）
     * @param app 指定的APP
     * @return 剩余时间（毫秒），如果可以自由使用则返回-1
     */
    public long getAppRemainingTime(CustomApp app) {
        if (app == null) {
            return -1;
        }
        long recordedRemaining = getRecordedRemainingTime(app);
        if (recordedRemaining > 0) {
            return recordedRemaining;
        }
        // 未处于解禁有效期内且悬浮窗正在当前 APP 显示时，返回 0 表示不可自由使用
        String pkg = app.getPackageName();
        if (com.book.mask.config.Share.isFloatingWindowVisible
                && com.book.mask.config.Share.currentApp != null
                && pkg != null
                && pkg.equals(com.book.mask.config.Share.currentApp.getPackageName())) {
            return 0;
        }

        return recordedRemaining;
    }

    /**
     * 仅根据上次关闭时间与解禁间隔计算剩余解禁时间，不受悬浮窗当前挂载/显示状态影响。
     * 用于判断某个已被手动隐藏的APP是否仍处于解禁时间范围内（暖窗口复用期间
     * {@code Share.isFloatingWindowVisible} 可能因跨APP复用而残留为 true，不能作为判据）。
     * @return 剩余时间（毫秒），如果可以自由使用则返回 -1
     */
    public long getRecordedRemainingTime(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return -1;
        }
        long lastCloseTime = getAppLastCloseTime(app);
        if (lastCloseTime <= 0) {
            // 从未关闭过，可以自由使用
            return -1;
        }

        // 使用上次关闭时记录的时间间隔，而不是当前设置的时间间隔
        int intervalSeconds = getAppLastCloseInterval(app);
        if (intervalSeconds <= 0) {
            return -1;
        }
        long intervalMs = Math.min(intervalSeconds, MAX_VALID_INTERVAL_SECONDS) * 1000L;
        long currentTime = System.currentTimeMillis();
        if (currentTime < lastCloseTime - CLOCK_ROLLBACK_TOLERANCE_MS) {
            // 系统时间明显回拨（或先调快解禁再回调），立即作废本次解禁记录
            mmkv.putLong(KEY_LAST_CLOSE_TIME + app.getPackageName(), 0L).commit();
            return -1;
        }

        long nextAvailableTime = lastCloseTime + intervalMs;

        if (currentTime >= nextAvailableTime) {
            // 已经超过等待时间，可以自由使用
            return -1;
        } else {
            // 还在等待期间，返回剩余时间并钳制到本次解禁时长上限
            long remainingTime = Math.min(intervalMs, nextAvailableTime - currentTime);
            android.util.Log.d("SettingsManager", "  结果: 剩余时间 " + remainingTime + "毫秒 (" + (remainingTime/1000) + "秒)");
            return remainingTime;
        }
    }
    
    /**
     * 获取APP监测开关状态
     */
    public Boolean isAppMonitoringEnabled(String packageName) {
        String key = KEY_APP_MONITORING_ENABLED + packageName;
        if (!mmkv.contains(key)) {
            return null; // 还没有设置过
        }
        return mmkv.getBoolean(key, false);
    }

    /**
     * 设置APP监测开关状态
     */
    public void setAppMonitoringEnabled(String packageName, boolean enabled) {
        String key = KEY_APP_MONITORING_ENABLED + packageName;
        mmkv.putBoolean(key, enabled).commit();
        android.util.Log.d("SettingsManager", "设置APP监测状态: " + packageName + " = " + enabled);
    }

    /**
     * 清除指定APP在本管理器中的所有持久化设置（监测开关、间隔、关闭记录、宽松计数等）
     */
    public void clearAppSettings(String packageName) {
        if (packageName == null) return;
        String[] keys = new String[] {
                KEY_SHOW_INTERVAL + packageName,
                KEY_RELAXED_CLOSE_COUNT + packageName,
                KEY_LAST_RELAXED_CLOSE_DATE + packageName,
                KEY_EIGHT_PM_CAP_DATE + packageName,
                KEY_EIGHT_PM_CAP_LIMIT + packageName,
                KEY_LAST_CLOSE_TIME + packageName,
                KEY_LAST_CLOSE_INTERVAL + packageName,
                KEY_LAST_CLOSE_RESET_RELAXED + packageName,
                KEY_APP_MONITORING_ENABLED + packageName,
        };
        for (String key : keys) {
            mmkv.removeValueForKey(key);
        }
        android.util.Log.d(TAG, "清除APP在RelaxManager中的所有设置: " + packageName);
    }

    /**
     * 清除所有 APP 的关闭时间与解禁间隔记录（供“重置所有APP悬浮窗状态”使用）。
     */
    public void clearAllAppCloseRecords() {
        String[] allKeys = mmkv.allKeys();
        if (allKeys == null) {
            return;
        }
        for (String key : allKeys) {
            if (key.startsWith(KEY_LAST_CLOSE_TIME)
                    || key.startsWith(KEY_LAST_CLOSE_INTERVAL)
                    || key.startsWith(KEY_LAST_CLOSE_RESET_RELAXED)) {
                mmkv.removeValueForKey(key);
            }
        }
        android.util.Log.d(TAG, "已清除所有APP的解禁关闭记录");
    }

    /**
     * 把指定APP在本管理器中的设置与当日宽松/解禁记录读入快照（未设置的键保持 null）。
     */
    public void captureInto(AppSettingsSnapshot snapshot, String packageName) {
        if (packageName == null) return;
        Boolean monitoring = isAppMonitoringEnabled(packageName);
        if (monitoring != null) {
            snapshot.monitoringEnabled = monitoring;
        }
        String showIntervalKey = KEY_SHOW_INTERVAL + packageName;
        if (mmkv.contains(showIntervalKey)) {
            snapshot.showInterval = mmkv.getInt(showIntervalKey, getMaxStrictInterval());
        }
        String relaxedCountKey = KEY_RELAXED_CLOSE_COUNT + packageName;
        if (mmkv.contains(relaxedCountKey)) {
            snapshot.relaxedCloseCount = mmkv.getInt(relaxedCountKey, 0);
        }
        String lastRelaxedDateKey = KEY_LAST_RELAXED_CLOSE_DATE + packageName;
        if (mmkv.contains(lastRelaxedDateKey)) {
            snapshot.lastRelaxedCloseDate = mmkv.getString(lastRelaxedDateKey, "");
        }
        String eightPmCapDateKey = KEY_EIGHT_PM_CAP_DATE + packageName;
        if (mmkv.contains(eightPmCapDateKey)) {
            snapshot.eightPmCapDate = mmkv.getString(eightPmCapDateKey, "");
        }
        String eightPmCapLimitKey = KEY_EIGHT_PM_CAP_LIMIT + packageName;
        if (mmkv.contains(eightPmCapLimitKey)) {
            snapshot.eightPmCapLimit = mmkv.getInt(eightPmCapLimitKey, 1);
        }
        String lastCloseTimeKey = KEY_LAST_CLOSE_TIME + packageName;
        if (mmkv.contains(lastCloseTimeKey)) {
            snapshot.lastCloseTime = mmkv.getLong(lastCloseTimeKey, 0L);
        }
        String lastCloseIntervalKey = KEY_LAST_CLOSE_INTERVAL + packageName;
        if (mmkv.contains(lastCloseIntervalKey)) {
            snapshot.lastCloseInterval = mmkv.getInt(lastCloseIntervalKey, getMaxStrictInterval());
        }
        String lastCloseResetKey = KEY_LAST_CLOSE_RESET_RELAXED + packageName;
        if (mmkv.contains(lastCloseResetKey)) {
            snapshot.lastCloseResetRelaxed = mmkv.getBoolean(lastCloseResetKey, false);
        }
    }

    /**
     * 从快照恢复指定APP的设置与当日宽松/解禁记录（仅恢复删除前确实存在的键）。
     */
    public void restoreFrom(AppSettingsSnapshot snapshot, String packageName) {
        if (packageName == null) return;
        boolean changed = false;
        if (snapshot.monitoringEnabled != null) {
            mmkv.putBoolean(KEY_APP_MONITORING_ENABLED + packageName, snapshot.monitoringEnabled);
            changed = true;
        }
        if (snapshot.showInterval != null) {
            mmkv.putInt(KEY_SHOW_INTERVAL + packageName, snapshot.showInterval);
            changed = true;
        }
        if (snapshot.relaxedCloseCount != null) {
            mmkv.putInt(KEY_RELAXED_CLOSE_COUNT + packageName, snapshot.relaxedCloseCount);
            changed = true;
        }
        if (snapshot.lastRelaxedCloseDate != null) {
            mmkv.putString(KEY_LAST_RELAXED_CLOSE_DATE + packageName, snapshot.lastRelaxedCloseDate);
            changed = true;
        }
        if (snapshot.eightPmCapDate != null) {
            mmkv.putString(KEY_EIGHT_PM_CAP_DATE + packageName, snapshot.eightPmCapDate);
            changed = true;
        }
        if (snapshot.eightPmCapLimit != null) {
            mmkv.putInt(KEY_EIGHT_PM_CAP_LIMIT + packageName, snapshot.eightPmCapLimit);
            changed = true;
        }
        if (snapshot.lastCloseTime != null) {
            mmkv.putLong(KEY_LAST_CLOSE_TIME + packageName, snapshot.lastCloseTime);
            changed = true;
        }
        if (snapshot.lastCloseInterval != null) {
            mmkv.putInt(KEY_LAST_CLOSE_INTERVAL + packageName, snapshot.lastCloseInterval);
            changed = true;
        }
        if (snapshot.lastCloseResetRelaxed != null) {
            mmkv.putBoolean(
                    KEY_LAST_CLOSE_RESET_RELAXED + packageName, snapshot.lastCloseResetRelaxed);
            changed = true;
        }
        if (changed) {
            mmkv.commit();
        }
    }

    /**
     * 检查APP是否应该被监测
     */
    public boolean shouldMonitorApp(String packageName) {
        Boolean isEnabled = isAppMonitoringEnabled(packageName);
        if (isEnabled == null) {
            // 如果还没有设置过，使用默认值
            return Share.judgeEnabled(packageName); // 小红书默认开启
        }
        return isEnabled;
    }

}
