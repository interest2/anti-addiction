package com.book.mask.personalize;

import android.content.Context;
import android.util.Log;

import com.book.mask.config.CustomApp;
import com.book.mask.config.Share;
import com.book.mask.util.DateUtils;
import com.tencent.mmkv.MMKV;

import java.util.List;

/**
 * 解禁时长和严格版/宽松版管理器
 * 用于管理应用的时间间隔设置和宽松版关闭次数统计
 */
public class RelaxManager {
    private static final String TAG = "RelaxManager";
    private static final long CLOCK_ROLLBACK_TOLERANCE_MS = 5_000L;
    public static final int MIN_VALID_INTERVAL_SECONDS = 30;
    public static final int MAX_VALID_INTERVAL_SECONDS = 1800;
    public static final int MIN_RECORDED_CLOSE_INTERVAL_SECONDS = 1;
    public static final int MAX_RECORDED_CLOSE_INTERVAL_SECONDS = Math.max(
            MAX_VALID_INTERVAL_SECONDS,
            LeisureTimeManager.RelaxedSlot.LARGE_1.getMaxMinutes() * 60);

    // 每个APP独立的设置键名前缀
    private static final String KEY_DEFAULT_SHOW_INTERVAL = "default_show_interval";
    static final String KEY_SHOW_INTERVAL = "app_show_interval_";
    private static final String KEY_RELAXED_SELECTED_DATE = "app_relaxed_selected_date_";
    private static final String KEY_RELAXED_SELECTED_DATE_INIT_DONE =
            "relaxed_selected_date_init_done";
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
        ensureLegacyRelaxedSelectionDatesInitialized();
    }

    /**
     * 升级当日平滑兼容：把存量未带日期戳的宽松档点选补标为当前额度日，
     * 避免升级瞬间突兀清空今日刚选的宽松版，同时确保次日凌晨 03:00 准时重置为默认严格版。
     */
    private void ensureLegacyRelaxedSelectionDatesInitialized() {
        if (mmkv.getBoolean(KEY_RELAXED_SELECTED_DATE_INIT_DONE, false)) {
            return;
        }
        String currentQuotaDate = DateUtils.getQuotaDate();
        String[] allKeys = mmkv.allKeys();
        if (allKeys != null) {
            for (String key : allKeys) {
                if (!key.startsWith(KEY_SHOW_INTERVAL)) {
                    continue;
                }
                String pkg = key.substring(KEY_SHOW_INTERVAL.length());
                if (pkg.isEmpty()) {
                    continue;
                }
                settlePendingStrictReset(pkg);
                int storedInterval = sanitizeIntervalSeconds(
                        mmkv.getInt(KEY_SHOW_INTERVAL + pkg, getMaxStrictInterval()));
                String selectedDateKey = KEY_RELAXED_SELECTED_DATE + pkg;
                if (isRelaxedInterval(storedInterval) && !mmkv.contains(selectedDateKey)) {
                    mmkv.putString(selectedDateKey, currentQuotaDate);
                }
            }
        }
        mmkv.putBoolean(KEY_RELAXED_SELECTED_DATE_INIT_DONE, true).commit();
    }

    /**
     * 按当前额度日结算指定 APP 的解禁时长：若点选的宽松档已跨过凌晨 03:00 仍未消费，
     * 则自动重置为默认严格版最长时长（120 秒）。
     */
    public boolean settleAppIntervalForCurrentQuotaDay(String packageName) {
        return settleAppIntervalForQuotaDate(packageName, DateUtils.getQuotaDate());
    }

    private boolean settleAppIntervalForQuotaDate(String packageName, String currentQuotaDate) {
        if (packageName == null || packageName.isEmpty()) {
            return false;
        }
        boolean changed = settlePendingStrictReset(packageName);
        String intervalKey = KEY_SHOW_INTERVAL + packageName;
        String selectedDateKey = KEY_RELAXED_SELECTED_DATE + packageName;
        int storedInterval = sanitizeIntervalSeconds(
                mmkv.getInt(intervalKey, getMaxStrictInterval()));
        if (!isRelaxedInterval(storedInterval)) {
            if (mmkv.contains(selectedDateKey)) {
                mmkv.removeValueForKey(selectedDateKey);
            }
            return changed;
        }
        String selectedDate = mmkv.getString(selectedDateKey, "");
        if (!currentQuotaDate.equals(selectedDate)) {
            mmkv.putInt(intervalKey, getMaxStrictInterval())
                .remove(selectedDateKey)
                .commit();
            return true;
        }
        return changed;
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

    static int sanitizeRecordedCloseIntervalSeconds(int seconds) {
        if (seconds < MIN_RECORDED_CLOSE_INTERVAL_SECONDS) {
            return 0;
        }
        if (seconds > MAX_RECORDED_CLOSE_INTERVAL_SECONDS) {
            return getMaxStrictInterval();
        }
        return seconds;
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
        return getAppIntervalAt(app, System.currentTimeMillis());
    }

    private int getAppIntervalAt(CustomApp app, long nowMillis) {
        if (app == null || app.getPackageName() == null) {
            return getMaxStrictInterval();
        }
        String packageName = app.getPackageName();
        settleAppIntervalForQuotaDate(packageName, DateUtils.getQuotaDate(nowMillis));
        String key = KEY_SHOW_INTERVAL + packageName;
        return sanitizeIntervalSeconds(mmkv.getInt(key, getMaxStrictInterval()));
    }

    /**
     * 设置指定APP的自动显示间隔（秒）
     */
    public void setAppInterval(CustomApp app, int seconds) {
        String packageName = app == null ? null : app.getPackageName();
        if (packageName == null) return;
        setAppIntervalByPackage(packageName, seconds);
    }

    /**
     * 按包名设置指定APP的自动显示间隔（秒），并同步维护宽松版点选的额度日归属。
     */
    public void setAppIntervalByPackage(String packageName, int seconds) {
        if (packageName == null || packageName.isEmpty()) return;

        int sanitizedSeconds = sanitizeIntervalSeconds(seconds);
        String key = KEY_SHOW_INTERVAL + packageName;
        String selectedDateKey = KEY_RELAXED_SELECTED_DATE + packageName;
        mmkv.putInt(key, sanitizedSeconds)
            .putBoolean(KEY_LAST_CLOSE_RESET_RELAXED + packageName, false);
        if (isRelaxedInterval(sanitizedSeconds)) {
            mmkv.putString(selectedDateKey, DateUtils.getQuotaDate());
        } else {
            mmkv.remove(selectedDateKey);
        }
        mmkv.commit();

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
        long now = System.currentTimeMillis();
        int interval = getAppIntervalAt(app, now);
        if (isRelaxedInterval(interval)) {
            int limit = getEffectiveRelaxedLimitCountAt(app, now);
            int used = getAppRelaxedCloseCountOn(app, DateUtils.getQuotaDate(now));
            if (limit - used <= 0) {
                return getMaxStrictInterval();
            }
        }
        return interval;
    }

    /**
     * 当前是否处于时段模式且当日有效管控总时长 ≤ 8 小时（此时单 APP 宽松次数临时上限为 1 次）。
     */
    public boolean isShortScheduleClampedToday() {
        return isShortScheduleClampedAt(System.currentTimeMillis());
    }

    private boolean isShortScheduleClampedAt(long nowMillis) {
        return scheduleManager.isShortScheduleActiveToday(nowMillis);
    }

    /**
     * 计算指定 APP 当前额度日实际生效的宽松次数上限（不改写用户持久化的原配置）。
     * 叠加两项规则：短时段日（1..480 分钟）钳位为最多 1 次；20:00 ~ 次日 03:00 按非破坏性结算上限收敛。
     */
    public int getEffectiveRelaxedLimitCount(CustomApp app) {
        return getEffectiveRelaxedLimitCountAt(app, System.currentTimeMillis());
    }

    private int getEffectiveRelaxedLimitCountAt(CustomApp app, long nowMillis) {
        if (app == null || app.getPackageName() == null) {
            return 1;
        }
        int baseLimit = CustomApp.clampRelaxedLimitCount(app.getRelaxedLimitCount());
        if (isShortScheduleClampedAt(nowMillis)) {
            baseLimit = Math.min(baseLimit, 1);
        }
        if (DateUtils.isInEveningQuotaCapWindow(nowMillis)) {
            String quotaDate = DateUtils.getQuotaDate(nowMillis);
            int capLimit = ensureEightPmCapSettled(app, baseLimit, quotaDate);
            baseLimit = Math.min(baseLimit, capLimit);
        }
        return Math.max(0, baseLimit);
    }

    /**
     * 计算指定 APP 当前额度日剩余的宽松次数（基于有效上限扣除当前额度日已用次数）。
     */
    public int getEffectiveRelaxedRemainingCount(CustomApp app) {
        if (app == null || app.getPackageName() == null) {
            return 0;
        }
        long now = System.currentTimeMillis();
        int limit = getEffectiveRelaxedLimitCountAt(app, now);
        int used = getAppRelaxedCloseCountOn(app, DateUtils.getQuotaDate(now));
        return Math.max(0, limit - used);
    }

    /**
     * 在晚间窗口（20:00 ~ 次日 03:00）内为所有 APP 执行非破坏性上限收敛结算。
     *
     * @return 是否有任意 APP 本次新写入了当前额度日的晚间上限记录
     */
    public boolean settleAfterEightPmForAllApps(List<CustomApp> apps) {
        long now = System.currentTimeMillis();
        if (apps == null || !DateUtils.isInEveningQuotaCapWindow(now)) {
            return false;
        }
        boolean anyChanged = false;
        String quotaDate = DateUtils.getQuotaDate(now);
        boolean shortClamped = isShortScheduleClampedAt(now);
        for (CustomApp app : apps) {
            if (app == null || app.getPackageName() == null) {
                continue;
            }
            String capDateKey = KEY_EIGHT_PM_CAP_DATE + app.getPackageName();
            if (quotaDate.equals(mmkv.getString(capDateKey, ""))) {
                continue;
            }
            int baseLimit = CustomApp.clampRelaxedLimitCount(app.getRelaxedLimitCount());
            if (shortClamped) {
                baseLimit = Math.min(baseLimit, 1);
            }
            int beforeRemaining = Math.max(0, baseLimit - getAppRelaxedCloseCountOn(app, quotaDate));
            ensureEightPmCapSettled(app, baseLimit, quotaDate);
            if (beforeRemaining > 1) {
                anyChanged = true;
            }
        }
        return anyChanged;
    }

    private int ensureEightPmCapSettled(CustomApp app, int currentBaseLimit, String quotaDate) {
        String pkg = app.getPackageName();
        String capDateKey = KEY_EIGHT_PM_CAP_DATE + pkg;
        String capLimitKey = KEY_EIGHT_PM_CAP_LIMIT + pkg;
        if (quotaDate.equals(mmkv.getString(capDateKey, ""))) {
            return mmkv.getInt(capLimitKey, currentBaseLimit);
        }
        int used = getAppRelaxedCloseCountOn(app, quotaDate);
        int remaining = Math.max(0, currentBaseLimit - used);
        // 若晚间结算时剩余超过 1 次，将当前额度日上限非破坏性地压至 used + 1（使剩余正好为 1）；否则保持原上限
        int settledCap = remaining > 1 ? (used + 1) : currentBaseLimit;
        mmkv.putString(capDateKey, quotaDate)
                .putInt(capLimitKey, settledCap)
                .commit();
        return settledCap;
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
     * 增加指定APP的宽松版关闭次数，并处理每日重置（凌晨 03:00）
     */
    public void incrementAppRelaxedCloseCount(CustomApp app) {
        String packageName = app.getPackageName();
        if (packageName == null) return;
        
        String currentDate = DateUtils.getQuotaDate();
        String countKey = KEY_RELAXED_CLOSE_COUNT + packageName;
        String dateKey = KEY_LAST_RELAXED_CLOSE_DATE + packageName;
        String lastDate = mmkv.getString(dateKey, "");
        
        int count = mmkv.getInt(countKey, 0);

        if (currentDate.equals(lastDate)) {
            // 是同一额度日，计数+1
            count++;
        } else {
            // 是新的额度日，重置为1
            count = 1;
        }

        mmkv.putInt(countKey, count)
             .putString(dateKey, currentDate)
             .commit();
        
        android.util.Log.d("SettingsManager", "APP " + packageName + " 宽松版关闭次数增加. 当前次数: " + count + " 额度日期: " + currentDate);
    }
    
    /**
     * 获取指定APP当前额度日的宽松版关闭次数
     */
    public int getAppRelaxedCloseCount(CustomApp app) {
        return getAppRelaxedCloseCountOn(app, DateUtils.getQuotaDate());
    }

    private int getAppRelaxedCloseCountOn(CustomApp app, String quotaDate) {
        String countKey = KEY_RELAXED_CLOSE_COUNT + app.getPackageName();
        String dateKey = KEY_LAST_RELAXED_CLOSE_DATE + app.getPackageName();
        String lastDate = mmkv.getString(dateKey, "");
        
        if (quotaDate.equals(lastDate)) {
            return mmkv.getInt(countKey, 0);
        }
        
        // 如果不是同一额度日，返回0
        return 0;
    }
    
    /**
     * 设置指定APP的宽松版关闭次数
     */
    public void setAppRelaxedCloseCount(CustomApp app, int count) {
        String currentDate = DateUtils.getQuotaDate();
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
        if (packageName == null || intervalSeconds <= 0) return;

        int recordedSeconds = Math.min(intervalSeconds, MAX_RECORDED_CLOSE_INTERVAL_SECONDS);
        settlePendingStrictReset(packageName);
        String timeKey = KEY_LAST_CLOSE_TIME + packageName;
        String intervalKey = KEY_LAST_CLOSE_INTERVAL + packageName;
        String resetRelaxedKey = KEY_LAST_CLOSE_RESET_RELAXED + packageName;
        long currentTime = System.currentTimeMillis();
        /* 立即将仍处于宽松档的后续解禁时长切回严格档最长时长，消除延迟标记窗口 */
        mmkv.putLong(timeKey, currentTime)
            .putInt(intervalKey, recordedSeconds)
            .putBoolean(resetRelaxedKey, false);
        if (resetRelaxedOnExpire && isRelaxedInterval(recordedSeconds)) {
            int storedInterval = mmkv.getInt(KEY_SHOW_INTERVAL + packageName, getMaxStrictInterval());
            if (isRelaxedInterval(storedInterval)) {
                mmkv.putInt(KEY_SHOW_INTERVAL + packageName, getMaxStrictInterval())
                    .remove(KEY_RELAXED_SELECTED_DATE + packageName);
            }
        }
        mmkv.commit();
        android.util.Log.d("SettingsManager", "记录APP " + packageName + " 关闭时间: " + formatTime(currentTime) + ", 使用间隔: " + recordedSeconds + "秒");
    }

    /**
     * 按包名立即结算历史遗留的“待切回严格档最长时长”标记。
     * 因正在生效的解禁倒计时仅依赖 {@link #KEY_LAST_CLOSE_INTERVAL}，此处无需等待倒计时到期。
     */
    public boolean settlePendingStrictReset(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return false;
        }
        String resetRelaxedKey = KEY_LAST_CLOSE_RESET_RELAXED + packageName;
        if (!mmkv.getBoolean(resetRelaxedKey, false)) {
            return false;
        }
        int storedInterval = mmkv.getInt(KEY_SHOW_INTERVAL + packageName, getMaxStrictInterval());
        if (isRelaxedInterval(storedInterval)) {
            mmkv.putInt(KEY_SHOW_INTERVAL + packageName, getMaxStrictInterval())
                .remove(KEY_RELAXED_SELECTED_DATE + packageName)
                .putBoolean(resetRelaxedKey, false)
                .commit();
            return true;
        }
        mmkv.putBoolean(resetRelaxedKey, false).commit();
        return false;
    }

    /**
     * 若存在历史遗留的“待切回严格档最长时长”标记，则立即补齐结算。
     */
    public boolean settlePendingStrictResetIfExpired(CustomApp app) {
        return app != null && settlePendingStrictReset(app.getPackageName());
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
        return sanitizeRecordedCloseIntervalSeconds(mmkv.getInt(key, getMaxStrictInterval()));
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
        long intervalMs = Math.min(intervalSeconds, MAX_RECORDED_CLOSE_INTERVAL_SECONDS) * 1000L;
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
                KEY_RELAXED_SELECTED_DATE + packageName,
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
            if (key.startsWith(KEY_LAST_CLOSE_RESET_RELAXED)) {
                settlePendingStrictReset(key.substring(KEY_LAST_CLOSE_RESET_RELAXED.length()));
            }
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
        settleAppIntervalForCurrentQuotaDay(packageName);
        Boolean monitoring = isAppMonitoringEnabled(packageName);
        if (monitoring != null) {
            snapshot.monitoringEnabled = monitoring;
        }
        String showIntervalKey = KEY_SHOW_INTERVAL + packageName;
        if (mmkv.contains(showIntervalKey)) {
            snapshot.showInterval = mmkv.getInt(showIntervalKey, getMaxStrictInterval());
        }
        String relaxedSelectedDateKey = KEY_RELAXED_SELECTED_DATE + packageName;
        if (mmkv.contains(relaxedSelectedDateKey)) {
            snapshot.relaxedSelectedDate = mmkv.getString(relaxedSelectedDateKey, "");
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
        if (snapshot.relaxedSelectedDate != null) {
            mmkv.putString(
                    KEY_RELAXED_SELECTED_DATE + packageName, snapshot.relaxedSelectedDate);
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
