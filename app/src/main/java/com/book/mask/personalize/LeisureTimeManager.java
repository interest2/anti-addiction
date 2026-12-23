package com.book.mask.personalize;

import android.content.Context;

import com.book.mask.util.DateUtils;
import com.tencent.mmkv.MMKV;

/**
 * 管理休闲时刻的配置、每日额度和运行状态。
 */
public class LeisureTimeManager {

    // 宽松版档位：全天时总共 3 次 = 大档 2 次 + 小档 1 次
    public static final int RELAXED_LARGE_DAILY_LIMIT = 2;       // 大档每日次数
    public static final int RELAXED_SHORT_DAILY_LIMIT = 1;       // 小档每日次数
    public static final int RELAXED_DAILY_TOTAL = 3;             // 每天总次数
    private static final long RELAXED_TRIGGER_COOLDOWN_MILLIS = 3 * 60 * 60_000L;
    private static final long CLOCK_ROLLBACK_TOLERANCE_MS = 5_000L;

    // 严格版固定档位：仅 2 分钟一档，每天最多 3 次
    public static final int STRICT_LEISURE_DURATION_MINUTES = 2;
    public static final int STRICT_LEISURE_DAILY_COUNT = 3;
    // 宽松版「窗口累计」模式的总窗口上限（分钟）
    public static final int RELAXED_WINDOW_MAX_MINUTES = 90;

    // 宽松版旧配置键（改档位方案后废弃，仅保留常量避免误用）
    static final String KEY_LEISURE_DURATION_MINUTES = "leisure_duration_minutes";
    static final String KEY_LEISURE_DAILY_COUNT = "leisure_daily_count";
    static final String KEY_LEISURE_USED_COUNT = "leisure_used_count";
    static final String KEY_LEISURE_LAST_USED_DATE = "leisure_last_used_date";
    static final String KEY_LEISURE_RELAXED_TIER = "leisure_relaxed_tier";
    static final String KEY_LEISURE_RELAXED_DURATION_MODE = "leisure_relaxed_duration_mode";
    // 宽松版两档时长与窗口累计时长：用户可在各档允许区间内修改
    static final String KEY_LEISURE_RELAXED_LARGE_MINUTES = "leisure_relaxed_large_minutes";
    static final String KEY_LEISURE_RELAXED_SHORT_MINUTES = "leisure_relaxed_short_minutes";
    static final String KEY_LEISURE_RELAXED_LARGE_WINDOW_MINUTES =
            "leisure_relaxed_large_window_minutes";
    static final String KEY_LEISURE_RELAXED_SHORT_WINDOW_MINUTES =
            "leisure_relaxed_short_window_minutes";
    static final String KEY_LEISURE_RELAXED_LARGE_USED = "leisure_relaxed_large_used";
    static final String KEY_LEISURE_RELAXED_SHORT_USED = "leisure_relaxed_short_used";
    // 晚间（20:00 ~ 次日 03:00）非破坏性实时结算键：记录当前额度日首次晚间结算时是否保留小档 1 次及后续已用次数
    static final String KEY_LEISURE_EIGHT_PM_SETTLED_DATE =
            "leisure_eight_pm_settled_date";
    static final String KEY_LEISURE_POST_EIGHT_PM_SHORT_GRANTED =
            "leisure_post_eight_pm_short_granted";
    static final String KEY_LEISURE_POST_EIGHT_PM_SHORT_USED =
            "leisure_post_eight_pm_short_used";
    static final String KEY_LEISURE_RELAXED_COOLDOWN_UNTIL =
            "leisure_relaxed_cooldown_until";
    static final String KEY_STRICT_LEISURE_USED_COUNT = "strict_leisure_used_count";
    static final String KEY_STRICT_LEISURE_LAST_USED_DATE =
            "strict_leisure_last_used_date";
    static final String KEY_LEISURE_ACTIVE_UNTIL = "leisure_active_until";
    static final String KEY_STRICT_LEISURE_ACTIVE_UNTIL =
            "strict_leisure_active_until";
    // 宽松版运行时会话状态键（窗口累计模式使用，不纳入备份）
    static final String KEY_LEISURE_ACTIVE_DURATION_MODE = "leisure_active_duration_mode";
    static final String KEY_LEISURE_WINDOW_END_AT = "leisure_window_end_at";
    static final String KEY_LEISURE_WINDOW_MAX_MS = "leisure_window_max_ms";
    static final String KEY_LEISURE_QUOTA_REMAINING_MS = "leisure_quota_remaining_ms";
    static final String KEY_LEISURE_QUOTA_MAX_MS = "leisure_quota_max_ms";
    static final String KEY_LEISURE_ACCUM_RUNNING_SINCE = "leisure_accum_running_since";
    static final String KEY_LEISURE_UNLOCKED_PACKAGES = "leisure_unlocked_packages";
    static final String KEY_LEISURE_ARMED = "leisure_armed";
    static final String KEY_LEISURE_ARMED_MODE = "leisure_armed_mode";

    /** 当日根据时段管控总时长计算的免答题休闲配额上限（共享总次数池 + 单档上限）。 */
    public static final class DailyLeisureQuota {
        public final int todayScheduledMinutes;
        public final boolean scheduleModeEnabled;
        public final int relaxedTotalLimit;
        public final int relaxedLargeLimit;
        public final int relaxedShortLimit;
        public final int strictLimit;

        DailyLeisureQuota(int todayScheduledMinutes,
                          boolean scheduleModeEnabled,
                          int relaxedTotalLimit,
                          int relaxedLargeLimit,
                          int relaxedShortLimit,
                          int strictLimit) {
            this.todayScheduledMinutes = todayScheduledMinutes;
            this.scheduleModeEnabled = scheduleModeEnabled;
            this.relaxedTotalLimit = relaxedTotalLimit;
            this.relaxedLargeLimit = relaxedLargeLimit;
            this.relaxedShortLimit = relaxedShortLimit;
            this.strictLimit = strictLimit;
        }

        public int getRelaxedTotalLimit() {
            return relaxedTotalLimit;
        }
    }

    public enum LeisureMode {
        RELAXED("relaxed"),
        STRICT("strict");

        private final String preferenceValue;

        LeisureMode(String preferenceValue) {
            this.preferenceValue = preferenceValue;
        }

        private static LeisureMode fromPreferenceValue(String value) {
            return STRICT.preferenceValue.equals(value) ? STRICT : RELAXED;
        }
    }

    /** 宽松版免答题的时长模式：有效期（自然时间连续倒计时）/ 窗口累计（仅在已解禁目标 APP 内扣减）。 */
    public enum RelaxedDurationMode {
        VALIDITY("validity"),
        WINDOW_ACCUMULATED("window_accumulated");

        private final String preferenceValue;

        RelaxedDurationMode(String preferenceValue) {
            this.preferenceValue = preferenceValue;
        }

        private static RelaxedDurationMode fromPreferenceValue(String value) {
            return WINDOW_ACCUMULATED.preferenceValue.equals(value)
                    ? WINDOW_ACCUMULATED
                    : VALIDITY;
        }
    }

    /** 宽松版的免答题档位：大档（默认 25 分钟，可改 15-40，默认窗口 60）与小档（默认 20 分钟，可改 10-20，默认窗口 45）。 */
    public enum LeisureTier {
        LARGE(
                KEY_LEISURE_RELAXED_LARGE_MINUTES,
                25,
                15,
                40,
                KEY_LEISURE_RELAXED_LARGE_WINDOW_MINUTES,
                60),
        SHORT(
                KEY_LEISURE_RELAXED_SHORT_MINUTES,
                20,
                10,
                20,
                KEY_LEISURE_RELAXED_SHORT_WINDOW_MINUTES,
                45);

        private final String minutesKey;
        private final int defaultMinutes;
        private final int minMinutes;
        private final int maxMinutes;
        private final String windowMinutesKey;
        private final int defaultWindowMinutes;

        LeisureTier(String minutesKey,
                    int defaultMinutes,
                    int minMinutes,
                    int maxMinutes,
                    String windowMinutesKey,
                    int defaultWindowMinutes) {
            this.minutesKey = minutesKey;
            this.defaultMinutes = defaultMinutes;
            this.minMinutes = minMinutes;
            this.maxMinutes = maxMinutes;
            this.windowMinutesKey = windowMinutesKey;
            this.defaultWindowMinutes = defaultWindowMinutes;
        }

        public int getMinMinutes() {
            return minMinutes;
        }

        public int getMaxMinutes() {
            return maxMinutes;
        }

        private int clampMinutes(int minutes) {
            return Math.max(minMinutes, Math.min(maxMinutes, minutes));
        }

        private int clampWindowMinutes(int windowMinutes, int baseMinutes) {
            return Math.max(baseMinutes, Math.min(RELAXED_WINDOW_MAX_MINUTES, windowMinutes));
        }
    }

    private final MMKV mmkv;
    private final ScheduleManager scheduleManager;

    public LeisureTimeManager(Context context) {
        mmkv = SettingsStorage.open();
        scheduleManager = new ScheduleManager(context);
    }

    /** 计算当日基于时段模式的免答题休闲额度上限（策略 A）。 */
    public DailyLeisureQuota getDailyQuota() {
        return getDailyQuota(System.currentTimeMillis());
    }

    public DailyLeisureQuota getDailyQuota(long nowMillis) {
        boolean scheduleEnabled = scheduleManager.isEffectiveScheduleModeEnabled();
        int minutes = scheduleEnabled ? scheduleManager.getTodayScheduledMinutes(nowMillis) : 0;
        return computeDailyQuota(scheduleEnabled, minutes);
    }

    static DailyLeisureQuota computeDailyQuota(boolean scheduleEnabled, int todayScheduledMinutes) {
        if (!scheduleEnabled) {
            return new DailyLeisureQuota(
                    ScheduleRule.MINUTES_PER_DAY,
                    false,
                    RELAXED_DAILY_TOTAL,
                    RELAXED_LARGE_DAILY_LIMIT,
                    RELAXED_SHORT_DAILY_LIMIT,
                    STRICT_LEISURE_DAILY_COUNT);
        }
        if (todayScheduledMinutes <= 0) {
            return new DailyLeisureQuota(0, true, 0, 0, 0, 0);
        }
        if (todayScheduledMinutes <= ScheduleManager.SHORT_SCHEDULE_MAX_MINUTES) {
            return new DailyLeisureQuota(todayScheduledMinutes, true, 1, 1, 1, STRICT_LEISURE_DAILY_COUNT);
        }
        if (todayScheduledMinutes <= ScheduleManager.MEDIUM_SCHEDULE_MAX_MINUTES) {
            return new DailyLeisureQuota(todayScheduledMinutes, true, 2, 2, 1, STRICT_LEISURE_DAILY_COUNT);
        }
        return new DailyLeisureQuota(
                todayScheduledMinutes, true,
                RELAXED_DAILY_TOTAL,
                RELAXED_LARGE_DAILY_LIMIT,
                RELAXED_SHORT_DAILY_LIMIT,
                STRICT_LEISURE_DAILY_COUNT);
    }

    static int computeDaytimeRelaxedRemaining(DailyLeisureQuota quota, int largeUsed, int shortUsed) {
        if (quota == null || quota.relaxedTotalLimit <= 0) {
            return 0;
        }
        int safeLargeUsed = Math.max(0, largeUsed);
        int safeShortUsed = Math.max(0, shortUsed);
        int poolRemaining = Math.max(0, quota.relaxedTotalLimit - (safeLargeUsed + safeShortUsed));
        int largeAvail = Math.max(0, quota.relaxedLargeLimit - safeLargeUsed);
        int shortAvail = Math.max(0, quota.relaxedShortLimit - safeShortUsed);
        return Math.min(poolRemaining, largeAvail + shortAvail);
    }

    static int computeLargeRemaining(
            DailyLeisureQuota quota, int largeUsed, int shortUsed, boolean inEveningCap) {
        if (inEveningCap || quota == null || quota.relaxedTotalLimit <= 0) {
            return 0;
        }
        int safeLargeUsed = Math.max(0, largeUsed);
        int safeShortUsed = Math.max(0, shortUsed);
        int poolRemaining = Math.max(0, quota.relaxedTotalLimit - (safeLargeUsed + safeShortUsed));
        return Math.min(poolRemaining, Math.max(0, quota.relaxedLargeLimit - safeLargeUsed));
    }

    static int computeShortRemaining(
            DailyLeisureQuota quota,
            int largeUsed,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmShortUsed) {
        if (quota == null || quota.relaxedTotalLimit <= 0) {
            return 0;
        }
        int safeLargeUsed = Math.max(0, largeUsed);
        int safeShortUsed = Math.max(0, shortUsed);
        if (inEveningCap) {
            int safePostUsed = Math.max(0, postEightPmShortUsed);
            if (safePostUsed >= 1) {
                return 0;
            }
            int shortUsedBeforeEightPm = Math.max(0, safeShortUsed - safePostUsed);
            return computeDaytimeRelaxedRemaining(quota, safeLargeUsed, shortUsedBeforeEightPm) > 0
                    ? 1 : 0;
        }
        int poolRemaining = Math.max(0, quota.relaxedTotalLimit - (safeLargeUsed + safeShortUsed));
        return Math.min(poolRemaining, Math.max(0, quota.relaxedShortLimit - safeShortUsed));
    }

    static int computeTotalRelaxedRemaining(
            DailyLeisureQuota quota,
            int largeUsed,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmShortUsed) {
        if (inEveningCap) {
            return computeShortRemaining(quota, largeUsed, shortUsed, true, postEightPmShortUsed);
        }
        return computeDaytimeRelaxedRemaining(quota, largeUsed, shortUsed);
    }

    /** 免答题时长：宽松版取当前所选档位的时长、严格版固定 2 分钟。 */
    public int getLeisureDurationMinutes(LeisureMode mode) {
        if (mode == LeisureMode.RELAXED) {
            LeisureTier effectiveTier = resolveEffectiveRelaxedTierForNow();
            return getRelaxedTierMinutes(effectiveTier);
        }
        return STRICT_LEISURE_DURATION_MINUTES;
    }

    /** 休闲时刻每日次数上限（随当日时段时长动态折算）。 */
    public int getLeisureDailyCount(LeisureMode mode) {
        DailyLeisureQuota quota = getDailyQuota();
        return mode == LeisureMode.RELAXED
                ? quota.getRelaxedTotalLimit()
                : quota.strictLimit;
    }

    public int getLeisureUsedCountToday(LeisureMode mode) {
        String quotaDate = DateUtils.getQuotaDate();
        if (mode == LeisureMode.RELAXED) {
            return getLargeUsedCountOn(quotaDate) + getShortUsedCountOn(quotaDate);
        }
        return getStrictUsedCountOn(quotaDate);
    }

    public int getLeisureRemainingCountToday(LeisureMode mode) {
        long now = System.currentTimeMillis();
        if (mode == LeisureMode.RELAXED) {
            return getRelaxedTotalRemainingCountAt(now);
        }
        String quotaDate = DateUtils.getQuotaDate(now);
        return Math.max(0, getDailyQuota(now).strictLimit - getStrictUsedCountOn(quotaDate));
    }

    private int getRelaxedTotalRemainingCountAt(long nowMillis) {
        DailyLeisureQuota quota = getDailyQuota(nowMillis);
        String quotaDate = DateUtils.getQuotaDate(nowMillis);
        boolean inEveningCap = DateUtils.isInEveningQuotaCapWindow(nowMillis);
        int postUsed = (inEveningCap && isEightPmSettledOn(quotaDate))
                ? mmkv.getInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0) : 0;
        return computeTotalRelaxedRemaining(
                quota,
                getLargeUsedCountOn(quotaDate),
                getShortUsedCountOn(quotaDate),
                inEveningCap,
                postUsed);
    }

    /**
     * 保存宽松版当前选中的档位（大档默认 25 分钟 / 小档默认 20 分钟）。
     */
    public void setSelectedRelaxedTier(LeisureTier tier) {
        if (tier == null) {
            throw new IllegalArgumentException("宽松版档位不能为 null");
        }
        mmkv.putString(KEY_LEISURE_RELAXED_TIER, tier.name()).commit();
    }

    /** 宽松版当前选中的档位，默认大档。 */
    public LeisureTier getSelectedRelaxedTier() {
        String value = mmkv.getString(KEY_LEISURE_RELAXED_TIER, LeisureTier.LARGE.name());
        try {
            return LeisureTier.valueOf(value);
        } catch (IllegalArgumentException e) {
            return LeisureTier.LARGE;
        }
    }

    /** 宽松版指定档位的解禁时长，取值收敛在该档位允许区间内。 */
    public int getRelaxedTierMinutes(LeisureTier tier) {
        return tier.clampMinutes(mmkv.getInt(tier.minutesKey, tier.defaultMinutes));
    }

    /** 保存宽松版指定档位的解禁时长；超出允许区间时按边界收敛，并同步提升低于新基准值的窗口时长。 */
    public void setRelaxedTierMinutes(LeisureTier tier, int minutes) {
        int clampedBase = tier.clampMinutes(minutes);
        android.content.SharedPreferences.Editor editor = mmkv.putInt(tier.minutesKey, clampedBase);
        if (mmkv.contains(tier.windowMinutesKey)) {
            int storedWindow = mmkv.getInt(tier.windowMinutesKey, tier.defaultWindowMinutes);
            if (storedWindow < clampedBase) {
                editor.putInt(tier.windowMinutesKey, clampedBase);
            }
        }
        editor.commit();
    }

    /** 宽松版当前配置的时长模式（默认有效期）。 */
    public RelaxedDurationMode getRelaxedDurationMode() {
        return RelaxedDurationMode.fromPreferenceValue(
                mmkv.getString(
                        KEY_LEISURE_RELAXED_DURATION_MODE,
                        RelaxedDurationMode.VALIDITY.preferenceValue));
    }

    /** 保存宽松版配置的时长模式。 */
    public void setRelaxedDurationMode(RelaxedDurationMode mode) {
        RelaxedDurationMode safeMode = mode != null ? mode : RelaxedDurationMode.VALIDITY;
        mmkv.putString(KEY_LEISURE_RELAXED_DURATION_MODE, safeMode.preferenceValue).commit();
    }

    /** 宽松版指定档位的窗口累计总时长（分钟），区间收敛在 [该档当前基准时长, 90]。 */
    public int getRelaxedTierWindowMinutes(LeisureTier tier) {
        int baseMinutes = getRelaxedTierMinutes(tier);
        return tier.clampWindowMinutes(
                mmkv.getInt(tier.windowMinutesKey, tier.defaultWindowMinutes), baseMinutes);
    }

    /** 保存宽松版指定档位的窗口累计总时长（分钟），区间收敛在 [该档当前基准时长, 90]。 */
    public void setRelaxedTierWindowMinutes(LeisureTier tier, int windowMinutes) {
        int baseMinutes = getRelaxedTierMinutes(tier);
        mmkv.putInt(tier.windowMinutesKey, tier.clampWindowMinutes(windowMinutes, baseMinutes))
                .commit();
    }

    /** 当前宽松版会话实际锁定的时长模式（未激活时默认返回 VALIDITY）。 */
    public RelaxedDurationMode getActiveRelaxedDurationMode() {
        return RelaxedDurationMode.fromPreferenceValue(
                mmkv.getString(
                        KEY_LEISURE_ACTIVE_DURATION_MODE,
                        RelaxedDurationMode.VALIDITY.preferenceValue));
    }

    /** 当前是否处于宽松版「窗口累计」运行中会话。 */
    public boolean isRelaxedWindowAccumulatedActive() {
        return getActiveRelaxedDurationMode() == RelaxedDurationMode.WINDOW_ACCUMULATED
                && getLeisureTimeRemainingMillis(LeisureMode.RELAXED) > 0L;
    }

    /** 当前宽松版「窗口累计」会话的自然截止时间戳（毫秒）；非该模式或已结束时返回 0。 */
    public long getRelaxedActiveWindowEndMillis() {
        if (!isRelaxedWindowAccumulatedActive()) {
            return 0L;
        }
        return mmkv.getLong(KEY_LEISURE_WINDOW_END_AT, 0L);
    }

    /** 将受控 APP 包名记入本次「窗口累计」会话的已解禁集合（去重）。 */
    public void recordWindowLeisureAppUnlocked(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        synchronized (LeisureTimeManager.class) {
            if (!isRelaxedWindowAccumulatedActive()) {
                return;
            }
            String existing = mmkv.getString(KEY_LEISURE_UNLOCKED_PACKAGES, "");
            if (containsPackage(existing, packageName)) {
                return;
            }
            String updated = (existing == null || existing.isEmpty())
                    ? packageName
                    : existing + "\n" + packageName;
            mmkv.putString(KEY_LEISURE_UNLOCKED_PACKAGES, updated).commit();
        }
    }

    /** 判断指定包名是否已在当前有效的「窗口累计」会话中点关过悬浮窗。 */
    public boolean isAppUnlockedByWindowLeisure(String packageName) {
        if (packageName == null || packageName.isEmpty() || !isRelaxedWindowAccumulatedActive()) {
            return false;
        }
        return containsPackage(mmkv.getString(KEY_LEISURE_UNLOCKED_PACKAGES, ""), packageName);
    }

    /**
     * 切换「窗口累计」会话的额度扣减状态：
     * 置为 {@code true} 时开始累计；置为 {@code false} 时结算本段耗时并暂停扣减。
     */
    public void setWindowLeisureAccumulating(boolean accumulating) {
        synchronized (LeisureTimeManager.class) {
            if (getActiveRelaxedDurationMode() != RelaxedDurationMode.WINDOW_ACCUMULATED) {
                return;
            }
            long now = System.currentTimeMillis();
            if (getWindowAccumulatedRemainingMillisAt(now) <= 0L) {
                return;
            }
            long runningSince = mmkv.getLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L);
            if (accumulating) {
                if (runningSince <= 0L) {
                    mmkv.putLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, now).commit();
                }
                return;
            }
            if (runningSince <= 0L) {
                return;
            }
            if (now < runningSince - CLOCK_ROLLBACK_TOLERANCE_MS) {
                clearWindowAccumulatedSession();
                return;
            }
            long maxQuotaMs = mmkv.getLong(KEY_LEISURE_QUOTA_MAX_MS, 0L);
            long storedQuota = mmkv.getLong(KEY_LEISURE_QUOTA_REMAINING_MS, 0L);
            long elapsed = Math.max(0L, now - runningSince);
            long remainingQuota = Math.min(maxQuotaMs, storedQuota - elapsed);
            if (remainingQuota <= 0L) {
                clearWindowAccumulatedSession();
            } else {
                mmkv.putLong(KEY_LEISURE_QUOTA_REMAINING_MS, remainingQuota)
                        .putLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L)
                        .commit();
            }
        }
    }

    private static boolean containsPackage(String storedPackages, String packageName) {
        if (storedPackages == null || storedPackages.isEmpty()
                || packageName == null || packageName.isEmpty()) {
            return false;
        }
        String[] parts = storedPackages.split("\n");
        for (String part : parts) {
            if (packageName.equals(part)) {
                return true;
            }
        }
        return false;
    }

    /** 宽松版大档当前额度日剩余次数（受当日时段配额与 20:00 ~ 次日 03:00 晚间收敛约束）。 */
    public int getLeisureLargeRemainingCountToday() {
        return getLeisureLargeRemainingCountAt(System.currentTimeMillis());
    }

    private int getLeisureLargeRemainingCountAt(long nowMillis) {
        DailyLeisureQuota quota = getDailyQuota(nowMillis);
        String quotaDate = DateUtils.getQuotaDate(nowMillis);
        return computeLargeRemaining(
                quota,
                getLargeUsedCountOn(quotaDate),
                getShortUsedCountOn(quotaDate),
                DateUtils.isInEveningQuotaCapWindow(nowMillis));
    }

    /** 宽松版小档当前额度日剩余次数（受当日时段配额与 20:00 ~ 次日 03:00 晚间收敛约束）。 */
    public int getLeisureShortRemainingCountToday() {
        return getLeisureShortRemainingCountAt(System.currentTimeMillis());
    }

    private int getLeisureShortRemainingCountAt(long nowMillis) {
        DailyLeisureQuota quota = getDailyQuota(nowMillis);
        String quotaDate = DateUtils.getQuotaDate(nowMillis);
        boolean inEveningCap = DateUtils.isInEveningQuotaCapWindow(nowMillis);
        int postUsed = (inEveningCap && isEightPmSettledOn(quotaDate))
                ? mmkv.getInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0) : 0;
        return computeShortRemaining(
                quota,
                getLargeUsedCountOn(quotaDate),
                getShortUsedCountOn(quotaDate),
                inEveningCap,
                postUsed);
    }

    /**
     * 返回宽松版某档位右侧的约束提示文案；无额外限制或总池已用尽时返回空字符串。
     */
    public String getRelaxedTierConstraintHintToday(LeisureTier tier) {
        if (tier == null) {
            return "";
        }
        long now = System.currentTimeMillis();
        DailyLeisureQuota quota = getDailyQuota(now);
        String quotaDate = DateUtils.getQuotaDate(now);
        boolean inEveningCap = DateUtils.isInEveningQuotaCapWindow(now);
        int largeUsed = getLargeUsedCountOn(quotaDate);
        int shortUsed = getShortUsedCountOn(quotaDate);
        int postUsed = (inEveningCap && isEightPmSettledOn(quotaDate))
                ? mmkv.getInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0) : 0;
        int totalRemaining = computeTotalRelaxedRemaining(
                quota, largeUsed, shortUsed, inEveningCap, postUsed);
        boolean isLargeTier = tier == LeisureTier.LARGE;
        int tierRemaining = isLargeTier
                ? computeLargeRemaining(quota, largeUsed, shortUsed, inEveningCap)
                : computeShortRemaining(quota, largeUsed, shortUsed, inEveningCap, postUsed);
        int tierLimit = isLargeTier ? quota.relaxedLargeLimit : quota.relaxedShortLimit;
        int tierUsed = isLargeTier ? largeUsed : shortUsed;
        return resolveRelaxedTierConstraintHint(
                totalRemaining, tierRemaining, tierLimit, tierUsed, isLargeTier, inEveningCap);
    }

    static String resolveRelaxedTierConstraintHint(
            int totalRemaining,
            int tierRemaining,
            int tierLimit,
            int tierUsed,
            boolean isLargeTier,
            boolean inEveningCap) {
        if (totalRemaining <= 0) {
            return "";
        }
        if (tierRemaining <= 0) {
            if (tierLimit > 0 && tierUsed >= tierLimit) {
                return "已达上限";
            }
            if (isLargeTier && inEveningCap) {
                return "晚间禁用";
            }
            return "已达上限";
        }
        if (tierRemaining < totalRemaining) {
            return "最多" + tierLimit + "次";
        }
        return "";
    }

    /**
     * 晚间（20:00 ~ 次日 03:00）的宽松休闲额度实时结算（非破坏性，不覆写日间已用次数）。
     * 只要当日配额允许宽松休闲且结算时尚有余额，就保留「小档 1 次」；大档在晚间窗口内不可用。
     *
     * @return 本次调用是否新执行了当前额度日的晚间结算
     */
    public boolean resetRelaxedRemainingToShort() {
        synchronized (LeisureTimeManager.class) {
            long now = System.currentTimeMillis();
            String quotaDate = DateUtils.getQuotaDate(now);
            if (!DateUtils.isInEveningQuotaCapWindow(now) || isEightPmSettledOn(quotaDate)) {
                return false;
            }
            ensureEightPmRelaxedSettled(quotaDate, getDailyQuota(now));
            return true;
        }
    }

    private boolean ensureEightPmRelaxedSettled(String quotaDate, DailyLeisureQuota quota) {
        synchronized (LeisureTimeManager.class) {
            if (quotaDate.equals(mmkv.getString(KEY_LEISURE_EIGHT_PM_SETTLED_DATE, ""))) {
                return mmkv.getBoolean(KEY_LEISURE_POST_EIGHT_PM_SHORT_GRANTED, false);
            }
            int remainingBeforeEightPm = computeDaytimeRelaxedRemaining(
                    quota, getLargeUsedCountOn(quotaDate), getShortUsedCountOn(quotaDate));
            boolean grantShort = quota.getRelaxedTotalLimit() > 0 && remainingBeforeEightPm > 0;
            mmkv.putString(KEY_LEISURE_EIGHT_PM_SETTLED_DATE, quotaDate)
                    .putBoolean(KEY_LEISURE_POST_EIGHT_PM_SHORT_GRANTED, grantShort)
                    .putInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0)
                    .commit();
            return grantShort;
        }
    }

    private boolean isEightPmSettledOn(String quotaDate) {
        return quotaDate.equals(mmkv.getString(KEY_LEISURE_EIGHT_PM_SETTLED_DATE, ""));
    }

    private LeisureTier resolveEffectiveRelaxedTierForNow() {
        return resolveEffectiveRelaxedTierAt(getSelectedRelaxedTier(), System.currentTimeMillis());
    }

    private LeisureTier resolveEffectiveRelaxedTierAt(LeisureTier tier, long nowMillis) {
        LeisureTier selected = tier != null ? tier : getSelectedRelaxedTier();
        int largeRemaining = getLeisureLargeRemainingCountAt(nowMillis);
        int shortRemaining = getLeisureShortRemainingCountAt(nowMillis);
        if (DateUtils.isInEveningQuotaCapWindow(nowMillis) && shortRemaining > 0) {
            return LeisureTier.SHORT;
        }
        if (selected == LeisureTier.LARGE
                && largeRemaining <= 0
                && shortRemaining > 0) {
            return LeisureTier.SHORT;
        }
        if (selected == LeisureTier.SHORT
                && shortRemaining <= 0
                && largeRemaining > 0) {
            return LeisureTier.LARGE;
        }
        return selected;
    }

    private int getLargeUsedCountOn(String quotaDate) {
        return isQuotaDateMatched(KEY_LEISURE_LAST_USED_DATE, quotaDate)
                ? mmkv.getInt(KEY_LEISURE_RELAXED_LARGE_USED, 0)
                : 0;
    }

    private int getShortUsedCountOn(String quotaDate) {
        return isQuotaDateMatched(KEY_LEISURE_LAST_USED_DATE, quotaDate)
                ? mmkv.getInt(KEY_LEISURE_RELAXED_SHORT_USED, 0)
                : 0;
    }

    private int getStrictUsedCountOn(String quotaDate) {
        return isQuotaDateMatched(KEY_STRICT_LEISURE_LAST_USED_DATE, quotaDate)
                ? mmkv.getInt(KEY_STRICT_LEISURE_USED_COUNT, 0)
                : 0;
    }

    private boolean isQuotaDateMatched(String dateKey, String quotaDate) {
        return quotaDate.equals(mmkv.getString(dateKey, ""));
    }

    /**
     * 跨额度日（凌晨 03:00）后把两档已用次数一起清零，并把共用的日期推进到当前额度日。
     * 必须在写入任一档已用次数前调用：两档共用一个日期 key，若只清写入档、
     * 另一档上一额度日的残留值会随日期推进被当成今日已用，凭空少掉次数。
     */
    private void rolloverRelaxedCountsIfNewDay(String quotaDate) {
        if (isQuotaDateMatched(KEY_LEISURE_LAST_USED_DATE, quotaDate)) {
            return;
        }
        mmkv.putInt(KEY_LEISURE_RELAXED_LARGE_USED, 0)
                .putInt(KEY_LEISURE_RELAXED_SHORT_USED, 0)
                .putString(KEY_LEISURE_LAST_USED_DATE, quotaDate)
                .commit();
    }

    public boolean isRelaxedTriggerCoolingDown() {
        return getRelaxedTriggerCooldownRemainingMillis() > 0;
    }

    public long getRelaxedTriggerCooldownRemainingMillis() {
        long cooldownUntil = mmkv.getLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, 0L);
        if (cooldownUntil <= 0L) {
            return 0L;
        }
        long now = System.currentTimeMillis();
        long remaining = cooldownUntil - now;
        if (remaining <= 0L) {
            return 0L;
        }
        if (remaining > RELAXED_TRIGGER_COOLDOWN_MILLIS + CLOCK_ROLLBACK_TOLERANCE_MS) {
            // 系统时间回拨时钳制到最大 3 小时冷却，避免长期锁死免答题
            mmkv.putLong(
                    KEY_LEISURE_RELAXED_COOLDOWN_UNTIL,
                    now + RELAXED_TRIGGER_COOLDOWN_MILLIS).commit();
            return RELAXED_TRIGGER_COOLDOWN_MILLIS;
        }
        return Math.min(remaining, RELAXED_TRIGGER_COOLDOWN_MILLIS);
    }

    public boolean isLeisureTimeActive(LeisureMode mode) {
        return getLeisureTimeRemainingMillis(mode) > 0;
    }

    public boolean isAnyLeisureTimeActive() {
        return isLeisureTimeActive(LeisureMode.RELAXED)
                || isLeisureTimeActive(LeisureMode.STRICT);
    }

    public long getMaxLeisureTimeRemainingMillis() {
        return Math.max(
                getLeisureTimeRemainingMillis(LeisureMode.RELAXED),
                getLeisureTimeRemainingMillis(LeisureMode.STRICT));
    }

    public LeisureMode getActiveLeisureMode() {
        for (LeisureMode mode : LeisureMode.values()) {
            if (isLeisureTimeActive(mode)) {
                return mode;
            }
        }
        return null;
    }

    public boolean isLeisureTimeArmed() {
        return mmkv.getBoolean(KEY_LEISURE_ARMED, false);
    }

    public boolean isLeisureTimeArmed(LeisureMode mode) {
        return isLeisureTimeArmed() && getArmedLeisureMode() == mode;
    }

    /**
     * 获取当前待触发休闲时刻配置的解禁时长；没有待触发模式时返回 {@code null}。
     */
    public Integer getArmedLeisureDurationMinutes() {
        if (!isLeisureTimeArmed()) {
            return null;
        }
        return getLeisureDurationMinutes(getArmedLeisureMode());
    }

    /**
     * 尝试开启一次休闲时刻。此时只进入待触发状态，关闭悬浮窗后才开始计时并消耗次数。
     *
     * @return 当前处于防沉迷生效时段、未开启、今日仍有次数并成功开启时返回 true
     */
    public boolean tryStartLeisureTime(LeisureMode mode) {
        synchronized (LeisureTimeManager.class) {
            if (!scheduleManager.isAntiAddictionActiveNow()) {
                return false;
            }
            if (isAnyLeisureTimeActive()) {
                return false;
            }
            if (mode == LeisureMode.RELAXED && isRelaxedTriggerCoolingDown()) {
                return false;
            }
            if (getLeisureRemainingCountToday(mode) <= 0) {
                return false;
            }

            mmkv.putString(KEY_LEISURE_ARMED_MODE, mode.preferenceValue)
                    .putBoolean(KEY_LEISURE_ARMED, true)
                    .commit();
            return true;
        }
    }

    /**
     * 取消尚未通过关闭悬浮窗激活的休闲时刻。
     */
    public boolean cancelPendingLeisureTime(LeisureMode mode) {
        synchronized (LeisureTimeManager.class) {
            if (!isLeisureTimeArmed(mode)) {
                return false;
            }
            mmkv.putBoolean(KEY_LEISURE_ARMED, false).commit();
            return true;
        }
    }

    /**
     * 若当前存在未触发的待激活休闲状态，立即清除（用于离开防沉迷生效时段）。
     */
    public boolean clearArmedIfPresent() {
        synchronized (LeisureTimeManager.class) {
            if (!isLeisureTimeArmed()) {
                return false;
            }
            mmkv.putBoolean(KEY_LEISURE_ARMED, false).commit();
            return true;
        }
    }

    /**
     * 首次关闭悬浮窗时正式开始全局休闲解禁，并只消耗一次所选档位额度。
     *
     * @return 成功触发的模式；非生效时段、没有待触发模式或所选档位不可用时返回 null
     */
    public LeisureMode activateLeisureTimeForClose(LeisureTier tier) {
        return activateLeisureTimeForClose(tier, null);
    }

    /**
     * 首次关闭悬浮窗时正式开始全局休闲解禁，并只消耗一次所选档位额度。
     *
     * @param tier                   宽松版选中的档位；严格版时传 null
     * @param initialUnlockedPackage 窗口累计模式下首个触发关闭的受控 APP 包名
     * @return 成功触发的模式；非生效时段、没有待触发模式或所选档位不可用时返回 null
     */
    public LeisureMode activateLeisureTimeForClose(
            LeisureTier tier, String initialUnlockedPackage) {
        synchronized (LeisureTimeManager.class) {
            if (!isLeisureTimeArmed()) {
                return null;
            }
            if (!scheduleManager.isAntiAddictionActiveNow()) {
                mmkv.putBoolean(KEY_LEISURE_ARMED, false).commit();
                return null;
            }
            LeisureMode mode = getArmedLeisureMode();
            if (isLeisureTimeActive(mode)) {
                mmkv.putBoolean(KEY_LEISURE_ARMED, false).commit();
                return null;
            }

            if (mode == LeisureMode.RELAXED) {
                return activateRelaxedLeisure(tier, initialUnlockedPackage);
            }
            return activateStrictLeisure();
        }
    }

    private LeisureMode activateRelaxedLeisure(LeisureTier tier, String initialUnlockedPackage) {
        if (isRelaxedTriggerCoolingDown()) {
            mmkv.putBoolean(KEY_LEISURE_ARMED, false).commit();
            return null;
        }
        long now = System.currentTimeMillis();
        String quotaDate = DateUtils.getQuotaDate(now);
        DailyLeisureQuota quota = getDailyQuota(now);
        if (quota.getRelaxedTotalLimit() <= 0) {
            mmkv.putBoolean(KEY_LEISURE_ARMED, false).commit();
            return null;
        }

        boolean inEveningCap = DateUtils.isInEveningQuotaCapWindow(now);
        LeisureTier effectiveTier = resolveEffectiveRelaxedTierAt(tier, now);
        if (getRemainingCountAt(effectiveTier, now) <= 0) {
            mmkv.putBoolean(KEY_LEISURE_ARMED, false).commit();
            return null;
        }

        if (inEveningCap) {
            // 晚间首次未先打开主界面直接触发时，先落库当前额度日的晚间结算日期，避免后续计数被重置或读回 0
            ensureEightPmRelaxedSettled(quotaDate, quota);
        }
        rolloverRelaxedCountsIfNewDay(quotaDate);
        int durationMinutes = getRelaxedTierMinutes(effectiveTier);
        RelaxedDurationMode durationMode = getRelaxedDurationMode();
        String tierUsedKey = effectiveTier == LeisureTier.LARGE
                ? KEY_LEISURE_RELAXED_LARGE_USED
                : KEY_LEISURE_RELAXED_SHORT_USED;
        int tierUsedCount = mmkv.getInt(tierUsedKey, 0);
        android.content.SharedPreferences.Editor editor = mmkv.putInt(tierUsedKey, tierUsedCount + 1)
                .putString(KEY_LEISURE_ACTIVE_DURATION_MODE, durationMode.preferenceValue)
                .putLong(
                        KEY_LEISURE_RELAXED_COOLDOWN_UNTIL,
                        now + RELAXED_TRIGGER_COOLDOWN_MILLIS)
                .putBoolean(KEY_LEISURE_ARMED, false);
        if (durationMode == RelaxedDurationMode.WINDOW_ACCUMULATED) {
            int windowMinutes = getRelaxedTierWindowMinutes(effectiveTier);
            long quotaMs = durationMinutes * 60_000L;
            long windowMs = windowMinutes * 60_000L;
            editor.putLong(KEY_LEISURE_ACTIVE_UNTIL, 0L)
                    .putLong(KEY_LEISURE_WINDOW_END_AT, now + windowMs)
                    .putLong(KEY_LEISURE_WINDOW_MAX_MS, windowMs)
                    .putLong(KEY_LEISURE_QUOTA_REMAINING_MS, quotaMs)
                    .putLong(KEY_LEISURE_QUOTA_MAX_MS, quotaMs)
                    .putLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, now)
                    .putString(
                            KEY_LEISURE_UNLOCKED_PACKAGES,
                            initialUnlockedPackage == null ? "" : initialUnlockedPackage);
        } else {
            editor.putLong(KEY_LEISURE_ACTIVE_UNTIL, now + durationMinutes * 60_000L)
                    .putLong(KEY_LEISURE_WINDOW_END_AT, 0L)
                    .putLong(KEY_LEISURE_WINDOW_MAX_MS, 0L)
                    .putLong(KEY_LEISURE_QUOTA_REMAINING_MS, 0L)
                    .putLong(KEY_LEISURE_QUOTA_MAX_MS, 0L)
                    .putLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L)
                    .putString(KEY_LEISURE_UNLOCKED_PACKAGES, "");
        }
        if (inEveningCap) {
            int postUsed = isEightPmSettledOn(quotaDate)
                    ? mmkv.getInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0) : 0;
            editor.putInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, postUsed + 1);
        }
        editor.commit();
        return LeisureMode.RELAXED;
    }

    private int getRemainingCountAt(LeisureTier tier, long nowMillis) {
        return tier == LeisureTier.LARGE
                ? getLeisureLargeRemainingCountAt(nowMillis)
                : getLeisureShortRemainingCountAt(nowMillis);
    }

    private LeisureMode activateStrictLeisure() {
        long now = System.currentTimeMillis();
        String quotaDate = DateUtils.getQuotaDate(now);
        int strictUsedCount = getStrictUsedCountOn(quotaDate);
        if (Math.max(0, getDailyQuota(now).strictLimit - strictUsedCount) <= 0) {
            mmkv.putBoolean(KEY_LEISURE_ARMED, false).commit();
            return null;
        }
        mmkv.putInt(KEY_STRICT_LEISURE_USED_COUNT, strictUsedCount + 1)
                .putString(KEY_STRICT_LEISURE_LAST_USED_DATE, quotaDate)
                .putLong(
                        KEY_STRICT_LEISURE_ACTIVE_UNTIL,
                        now + getLeisureDurationMinutes(LeisureMode.STRICT) * 60_000L)
                .putBoolean(KEY_LEISURE_ARMED, false)
                .commit();
        return LeisureMode.STRICT;
    }

    private LeisureMode getArmedLeisureMode() {
        return LeisureMode.fromPreferenceValue(mmkv.getString(
                KEY_LEISURE_ARMED_MODE, LeisureMode.RELAXED.preferenceValue));
    }

    public long getLeisureTimeRemainingMillis(LeisureMode mode) {
        if (mode == LeisureMode.RELAXED
                && getActiveRelaxedDurationMode() == RelaxedDurationMode.WINDOW_ACCUMULATED) {
            return getWindowAccumulatedRemainingMillisAt(System.currentTimeMillis());
        }
        String key = getLeisureActiveUntilKey(mode);
        long activeUntil = mmkv.getLong(key, 0L);
        if (activeUntil <= 0L) {
            return 0L;
        }
        long now = System.currentTimeMillis();
        long remaining = activeUntil - now;
        if (remaining <= 0L) {
            return 0L;
        }
        long maxAllowedMs = (mode == LeisureMode.STRICT
                ? STRICT_LEISURE_DURATION_MINUTES
                : LeisureTier.LARGE.getMaxMinutes()) * 60_000L;
        if (remaining > maxAllowedMs + CLOCK_ROLLBACK_TOLERANCE_MS) {
            // 系统时间回拨/先调快再回调时立即失效，避免免答题无限期延续
            mmkv.putLong(key, 0L).commit();
            return 0L;
        }
        return Math.min(remaining, maxAllowedMs);
    }

    private long getWindowAccumulatedRemainingMillisAt(long now) {
        long windowEndAt = mmkv.getLong(KEY_LEISURE_WINDOW_END_AT, 0L);
        long maxWindowMs = mmkv.getLong(KEY_LEISURE_WINDOW_MAX_MS, 0L);
        long storedQuota = mmkv.getLong(KEY_LEISURE_QUOTA_REMAINING_MS, 0L);
        long maxQuotaMs = mmkv.getLong(KEY_LEISURE_QUOTA_MAX_MS, 0L);
        long runningSince = mmkv.getLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L);
        if (windowEndAt <= 0L && storedQuota <= 0L && runningSince <= 0L) {
            return 0L;
        }
        if (windowEndAt <= 0L || maxWindowMs <= 0L || storedQuota <= 0L || maxQuotaMs <= 0L) {
            clearWindowAccumulatedSession();
            return 0L;
        }
        long windowRemaining = windowEndAt - now;
        if (windowRemaining <= 0L || windowRemaining > maxWindowMs + CLOCK_ROLLBACK_TOLERANCE_MS) {
            clearWindowAccumulatedSession();
            return 0L;
        }
        if (storedQuota > maxQuotaMs + CLOCK_ROLLBACK_TOLERANCE_MS) {
            clearWindowAccumulatedSession();
            return 0L;
        }
        long quotaRemaining = storedQuota;
        if (runningSince > 0L) {
            if (now < runningSince - CLOCK_ROLLBACK_TOLERANCE_MS) {
                clearWindowAccumulatedSession();
                return 0L;
            }
            quotaRemaining = storedQuota - Math.max(0L, now - runningSince);
            if (quotaRemaining <= 0L) {
                clearWindowAccumulatedSession();
                return 0L;
            }
        }
        return Math.min(Math.min(quotaRemaining, maxQuotaMs), Math.min(windowRemaining, maxWindowMs));
    }

    private void clearWindowAccumulatedSession() {
        mmkv.putLong(KEY_LEISURE_WINDOW_END_AT, 0L)
                .putLong(KEY_LEISURE_WINDOW_MAX_MS, 0L)
                .putLong(KEY_LEISURE_QUOTA_REMAINING_MS, 0L)
                .putLong(KEY_LEISURE_QUOTA_MAX_MS, 0L)
                .putLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L)
                .putString(KEY_LEISURE_UNLOCKED_PACKAGES, "")
                .commit();
    }

    private static String getLeisureActiveUntilKey(LeisureMode mode) {
        return mode == LeisureMode.STRICT
                ? KEY_STRICT_LEISURE_ACTIVE_UNTIL
                : KEY_LEISURE_ACTIVE_UNTIL;
    }
}
