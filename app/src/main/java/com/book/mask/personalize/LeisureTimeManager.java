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
    static final long RELAXED_TRIGGER_COOLDOWN_MILLIS = 3 * 60 * 60_000L;
    private static final long CLOCK_ROLLBACK_TOLERANCE_MS = 5_000L;
    private static final long MIN_COUNTDOWN_REFRESH_DELAY_MS = 50L;
    private static final long COUNTDOWN_BOUNDARY_CUSHION_MS = 20L;

    // 严格版固定档位：仅 2 分钟一档，每天最多 3 次
    public static final int STRICT_LEISURE_DURATION_MINUTES = 2;
    public static final int STRICT_LEISURE_DAILY_COUNT = 3;
    // 宽松版「窗口累计」模式的总窗口上限（分钟）
    public static final int RELAXED_WINDOW_MAX_MINUTES = 90;
    public static final int RELAXED_SHORT_WINDOW_MAX_MINUTES = 60;

    // 宽松版旧配置键（迁移与旧版备份兼容使用，请勿复用为新配置键）
    static final String KEY_LEISURE_DURATION_MINUTES = "leisure_duration_minutes";
    static final String KEY_LEISURE_DAILY_COUNT = "leisure_daily_count";
    static final String KEY_LEISURE_USED_COUNT = "leisure_used_count";
    static final String KEY_LEISURE_LAST_USED_DATE = "leisure_last_used_date";
    static final String KEY_LEISURE_RELAXED_TIER = "leisure_relaxed_tier";
    static final String KEY_LEISURE_RELAXED_DURATION_MODE = "leisure_relaxed_duration_mode";
    static final String KEY_LEISURE_RELAXED_LARGE_MINUTES = "leisure_relaxed_large_minutes";
    static final String KEY_LEISURE_RELAXED_SHORT_MINUTES = "leisure_relaxed_short_minutes";
    static final String KEY_LEISURE_RELAXED_LARGE_WINDOW_MINUTES =
            "leisure_relaxed_large_window_minutes";
    static final String KEY_LEISURE_RELAXED_SHORT_WINDOW_MINUTES =
            "leisure_relaxed_short_window_minutes";
    static final String KEY_LEISURE_RELAXED_LARGE_USED = "leisure_relaxed_large_used";
    static final String KEY_LEISURE_RELAXED_SHORT_USED = "leisure_relaxed_short_used";
    // 宽松版 3 槽位独立配置键（纳入备份）
    static final String KEY_LEISURE_RELAXED_SELECTED_SLOT = "leisure_relaxed_selected_slot";
    static final String KEY_LEISURE_RELAXED_LARGE_1_MINUTES =
            "leisure_relaxed_slot_large1_minutes";
    static final String KEY_LEISURE_RELAXED_LARGE_2_MINUTES =
            "leisure_relaxed_slot_large2_minutes";
    static final String KEY_LEISURE_RELAXED_SHORT_SLOT_MINUTES =
            "leisure_relaxed_slot_short_minutes";
    static final String KEY_LEISURE_RELAXED_LARGE_1_MODE =
            "leisure_relaxed_slot_large1_mode";
    static final String KEY_LEISURE_RELAXED_LARGE_2_MODE =
            "leisure_relaxed_slot_large2_mode";
    static final String KEY_LEISURE_RELAXED_SHORT_SLOT_MODE =
            "leisure_relaxed_slot_short_mode";
    static final String KEY_LEISURE_RELAXED_LARGE_1_WINDOW_MINUTES =
            "leisure_relaxed_slot_large1_window_minutes";
    static final String KEY_LEISURE_RELAXED_LARGE_2_WINDOW_MINUTES =
            "leisure_relaxed_slot_large2_window_minutes";
    static final String KEY_LEISURE_RELAXED_SHORT_SLOT_WINDOW_MINUTES =
            "leisure_relaxed_slot_short_window_minutes";
    // 宽松版 3 槽位迁移与运行时使用标记（不纳入备份）
    static final String KEY_LEISURE_SLOT_MIGRATED = "leisure_relaxed_slot_v1_migrated";
    static final String KEY_LEISURE_RELAXED_LARGE_1_USED = "leisure_relaxed_large_1_used";
    static final String KEY_LEISURE_RELAXED_LARGE_2_USED = "leisure_relaxed_large_2_used";
    // 晚间（20:00 ~ 次日 03:00）非破坏性实时结算键：记录当前额度日结算日期及晚间已消费次数（键名沿用以兼容升级）
    static final String KEY_LEISURE_EIGHT_PM_SETTLED_DATE =
            "leisure_eight_pm_settled_date";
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
    // 宽松版运行时会话状态键（窗口累计模式与活跃槽位使用，不纳入备份）
    static final String KEY_LEISURE_ACTIVE_DURATION_MODE = "leisure_active_duration_mode";
    static final String KEY_LEISURE_ACTIVE_RELAXED_SLOT = "leisure_active_relaxed_slot";
    static final String KEY_LEISURE_WINDOW_END_AT = "leisure_window_end_at";
    static final String KEY_LEISURE_WINDOW_MAX_MS = "leisure_window_max_ms";
    static final String KEY_LEISURE_QUOTA_REMAINING_MS = "leisure_quota_remaining_ms";
    static final String KEY_LEISURE_QUOTA_MAX_MS = "leisure_quota_max_ms";
    static final String KEY_LEISURE_ACCUM_RUNNING_SINCE = "leisure_accum_running_since";
    static final String KEY_LEISURE_AWAY_RUNNING_SINCE = "leisure_away_running_since";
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

        /** 当日是否因启用指定时段而缩减了免答题宽松版次数上限。 */
        public boolean isRelaxedQuotaReduced() {
            return scheduleModeEnabled
                    && (relaxedTotalLimit < RELAXED_DAILY_TOTAL
                            || relaxedLargeLimit < RELAXED_LARGE_DAILY_LIMIT
                            || relaxedShortLimit < RELAXED_SHORT_DAILY_LIMIT);
        }
    }

    /** 宽松版免答题余次行的展示信息（含晚间收敛与共享池任选说明）。 */
    public static final class RelaxedRemainingDisplay {
        public final int remainingCount;
        public final int dailyLimit;
        public final String baseText;
        public final String suffixText;
        public final boolean eveningCapped;
        public final boolean eveningExhausted;

        RelaxedRemainingDisplay(
                int remainingCount,
                int dailyLimit,
                String baseText,
                String suffixText,
                boolean eveningCapped,
                boolean eveningExhausted) {
            this.remainingCount = remainingCount;
            this.dailyLimit = dailyLimit;
            this.baseText = baseText;
            this.suffixText = suffixText;
            this.eveningCapped = eveningCapped;
            this.eveningExhausted = eveningExhausted;
        }

        public String fullText() {
            return suffixText.isEmpty() ? baseText : baseText + " · " + suffixText;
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

    /** 宽松版免答题的时长模式：连续计时（自然时间连续倒计时）/ 弹性计时（在已解禁目标 APP 内原速扣减，离开期间按「剩余可用时长/剩余窗口时长」减速扣减）。 */
    public enum RelaxedDurationMode {
        VALIDITY("validity"),
        WINDOW_ACCUMULATED("window_accumulated");

        private final String preferenceValue;

        RelaxedDurationMode(String preferenceValue) {
            this.preferenceValue = preferenceValue;
        }

        static RelaxedDurationMode fromPreferenceValue(String value) {
            return WINDOW_ACCUMULATED.preferenceValue.equals(value)
                    ? WINDOW_ACCUMULATED
                    : VALIDITY;
        }
    }

    /** 宽松版的 3 个独立配置槽位：大档 1（默认 30 / 连续计时）、大档 2（默认 30 / 弹性 60）、小档（默认 20 / 连续计时）。 */
    public enum RelaxedSlot {
        LARGE_1(
                "大档 1",
                true,
                KEY_LEISURE_RELAXED_LARGE_1_MINUTES,
                30,
                15,
                40,
                KEY_LEISURE_RELAXED_LARGE_1_MODE,
                RelaxedDurationMode.VALIDITY,
                KEY_LEISURE_RELAXED_LARGE_1_WINDOW_MINUTES,
                60,
                RELAXED_WINDOW_MAX_MINUTES),
        LARGE_2(
                "大档 2",
                true,
                KEY_LEISURE_RELAXED_LARGE_2_MINUTES,
                30,
                15,
                40,
                KEY_LEISURE_RELAXED_LARGE_2_MODE,
                RelaxedDurationMode.WINDOW_ACCUMULATED,
                KEY_LEISURE_RELAXED_LARGE_2_WINDOW_MINUTES,
                60,
                RELAXED_WINDOW_MAX_MINUTES),
        SHORT(
                "小档",
                false,
                KEY_LEISURE_RELAXED_SHORT_SLOT_MINUTES,
                20,
                10,
                20,
                KEY_LEISURE_RELAXED_SHORT_SLOT_MODE,
                RelaxedDurationMode.VALIDITY,
                KEY_LEISURE_RELAXED_SHORT_SLOT_WINDOW_MINUTES,
                40,
                RELAXED_SHORT_WINDOW_MAX_MINUTES);

        private final String displayName;
        private final boolean large;
        private final String minutesKey;
        private final int defaultMinutes;
        private final int minMinutes;
        private final int maxMinutes;
        private final String modeKey;
        private final RelaxedDurationMode defaultDurationMode;
        private final String windowMinutesKey;
        private final int defaultWindowMinutes;
        private final int maxWindowMinutes;

        RelaxedSlot(String displayName,
                    boolean large,
                    String minutesKey,
                    int defaultMinutes,
                    int minMinutes,
                    int maxMinutes,
                    String modeKey,
                    RelaxedDurationMode defaultDurationMode,
                    String windowMinutesKey,
                    int defaultWindowMinutes,
                    int maxWindowMinutes) {
            this.displayName = displayName;
            this.large = large;
            this.minutesKey = minutesKey;
            this.defaultMinutes = defaultMinutes;
            this.minMinutes = minMinutes;
            this.maxMinutes = maxMinutes;
            this.modeKey = modeKey;
            this.defaultDurationMode = defaultDurationMode;
            this.windowMinutesKey = windowMinutesKey;
            this.defaultWindowMinutes = defaultWindowMinutes;
            this.maxWindowMinutes = maxWindowMinutes;
        }

        public String getDisplayName() {
            return displayName;
        }

        public boolean isLarge() {
            return large;
        }

        public int getMinMinutes() {
            return minMinutes;
        }

        public int getMaxMinutes() {
            return maxMinutes;
        }

        public RelaxedDurationMode getDefaultDurationMode() {
            return defaultDurationMode;
        }

        public int getDefaultWindowMinutes() {
            return defaultWindowMinutes;
        }

        public int getMaxWindowMinutes() {
            return maxWindowMinutes;
        }

        public int clampMinutes(int minutes) {
            return Math.max(minMinutes, Math.min(maxMinutes, minutes));
        }

        private int clampWindowMinutes(int windowMinutes, int baseMinutes) {
            return Math.max(baseMinutes, Math.min(maxWindowMinutes, windowMinutes));
        }

        static RelaxedSlot fromName(String value) {
            if (value == null) {
                return LARGE_1;
            }
            try {
                return RelaxedSlot.valueOf(value);
            } catch (IllegalArgumentException e) {
                return LARGE_1;
            }
        }
    }

    private final MMKV mmkv;
    private final ScheduleManager scheduleManager;

    public LeisureTimeManager(Context context) {
        mmkv = SettingsStorage.open();
        scheduleManager = new ScheduleManager(context);
        migrateLegacyTierDataIfNeeded();
    }

    /** 一次性将旧版「大档/小档共用模式」配置及当日已用次数平滑迁移到 3 个独立槽位。 */
    private void migrateLegacyTierDataIfNeeded() {
        if (mmkv.getBoolean(KEY_LEISURE_SLOT_MIGRATED, false)) {
            return;
        }
        synchronized (LeisureTimeManager.class) {
            if (mmkv.getBoolean(KEY_LEISURE_SLOT_MIGRATED, false)) {
                return;
            }
            android.content.SharedPreferences.Editor editor = mmkv.edit();
            int largeBase = RelaxedSlot.LARGE_1.defaultMinutes;
            if (mmkv.contains(KEY_LEISURE_RELAXED_LARGE_MINUTES)) {
                largeBase = RelaxedSlot.LARGE_1.clampMinutes(
                        mmkv.getInt(KEY_LEISURE_RELAXED_LARGE_MINUTES, largeBase));
                if (!mmkv.contains(KEY_LEISURE_RELAXED_LARGE_1_MINUTES)) {
                    editor.putInt(KEY_LEISURE_RELAXED_LARGE_1_MINUTES, largeBase);
                }
                if (!mmkv.contains(KEY_LEISURE_RELAXED_LARGE_2_MINUTES)) {
                    editor.putInt(KEY_LEISURE_RELAXED_LARGE_2_MINUTES, largeBase);
                }
            }
            int shortBase = RelaxedSlot.SHORT.defaultMinutes;
            if (mmkv.contains(KEY_LEISURE_RELAXED_SHORT_MINUTES)) {
                shortBase = RelaxedSlot.SHORT.clampMinutes(
                        mmkv.getInt(KEY_LEISURE_RELAXED_SHORT_MINUTES, shortBase));
                if (!mmkv.contains(KEY_LEISURE_RELAXED_SHORT_SLOT_MINUTES)) {
                    editor.putInt(KEY_LEISURE_RELAXED_SHORT_SLOT_MINUTES, shortBase);
                }
            }
            if (mmkv.contains(KEY_LEISURE_RELAXED_LARGE_WINDOW_MINUTES)) {
                int largeWindow = RelaxedSlot.LARGE_1.clampWindowMinutes(
                        mmkv.getInt(KEY_LEISURE_RELAXED_LARGE_WINDOW_MINUTES,
                                RelaxedSlot.LARGE_1.defaultWindowMinutes),
                        largeBase);
                if (!mmkv.contains(KEY_LEISURE_RELAXED_LARGE_1_WINDOW_MINUTES)) {
                    editor.putInt(KEY_LEISURE_RELAXED_LARGE_1_WINDOW_MINUTES, largeWindow);
                }
                if (!mmkv.contains(KEY_LEISURE_RELAXED_LARGE_2_WINDOW_MINUTES)) {
                    editor.putInt(KEY_LEISURE_RELAXED_LARGE_2_WINDOW_MINUTES, largeWindow);
                }
            }
            if (mmkv.contains(KEY_LEISURE_RELAXED_SHORT_WINDOW_MINUTES)) {
                int shortWindow = RelaxedSlot.SHORT.clampWindowMinutes(
                        mmkv.getInt(KEY_LEISURE_RELAXED_SHORT_WINDOW_MINUTES,
                                RelaxedSlot.SHORT.defaultWindowMinutes),
                        shortBase);
                if (!mmkv.contains(KEY_LEISURE_RELAXED_SHORT_SLOT_WINDOW_MINUTES)) {
                    editor.putInt(KEY_LEISURE_RELAXED_SHORT_SLOT_WINDOW_MINUTES, shortWindow);
                }
            }
            if (mmkv.contains(KEY_LEISURE_RELAXED_DURATION_MODE)) {
                String modeValue = RelaxedDurationMode.fromPreferenceValue(
                        mmkv.getString(KEY_LEISURE_RELAXED_DURATION_MODE,
                                RelaxedDurationMode.VALIDITY.preferenceValue)).preferenceValue;
                if (!mmkv.contains(KEY_LEISURE_RELAXED_LARGE_1_MODE)) {
                    editor.putString(KEY_LEISURE_RELAXED_LARGE_1_MODE, modeValue);
                }
                if (!mmkv.contains(KEY_LEISURE_RELAXED_LARGE_2_MODE)) {
                    editor.putString(KEY_LEISURE_RELAXED_LARGE_2_MODE, modeValue);
                }
                if (!mmkv.contains(KEY_LEISURE_RELAXED_SHORT_SLOT_MODE)) {
                    editor.putString(KEY_LEISURE_RELAXED_SHORT_SLOT_MODE, modeValue);
                }
            }
            if (mmkv.contains(KEY_LEISURE_RELAXED_TIER)
                    && !mmkv.contains(KEY_LEISURE_RELAXED_SELECTED_SLOT)) {
                String legacyTier = mmkv.getString(KEY_LEISURE_RELAXED_TIER, "LARGE");
                editor.putString(
                        KEY_LEISURE_RELAXED_SELECTED_SLOT,
                        "SHORT".equals(legacyTier)
                                ? RelaxedSlot.SHORT.name()
                                : RelaxedSlot.LARGE_1.name());
            }
            String quotaDate = DateUtils.getQuotaDate();
            if (quotaDate.equals(mmkv.getString(KEY_LEISURE_LAST_USED_DATE, ""))
                    && !mmkv.contains(KEY_LEISURE_RELAXED_LARGE_1_USED)) {
                int legacyLargeUsed = mmkv.getInt(KEY_LEISURE_RELAXED_LARGE_USED, 0);
                editor.putBoolean(KEY_LEISURE_RELAXED_LARGE_1_USED, legacyLargeUsed >= 1);
                editor.putBoolean(KEY_LEISURE_RELAXED_LARGE_2_USED, legacyLargeUsed >= 2);
            }
            editor.putBoolean(KEY_LEISURE_SLOT_MIGRATED, true).commit();
        }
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

    public static DailyLeisureQuota computeDailyQuota(boolean scheduleEnabled, int todayScheduledMinutes) {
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
            DailyLeisureQuota quota,
            int largeUsed,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmUsed) {
        int totalRemaining = computeTotalRelaxedRemaining(
                quota, largeUsed, shortUsed, inEveningCap, postEightPmUsed);
        if (totalRemaining <= 0) {
            return 0;
        }
        return Math.min(
                totalRemaining,
                Math.max(0, quota.relaxedLargeLimit - Math.max(0, largeUsed)));
    }

    static int computeShortRemaining(
            DailyLeisureQuota quota,
            int largeUsed,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmUsed) {
        int totalRemaining = computeTotalRelaxedRemaining(
                quota, largeUsed, shortUsed, inEveningCap, postEightPmUsed);
        if (totalRemaining <= 0) {
            return 0;
        }
        return Math.min(
                totalRemaining,
                Math.max(0, quota.relaxedShortLimit - Math.max(0, shortUsed)));
    }

    static int computeTotalRelaxedRemaining(
            DailyLeisureQuota quota,
            int largeUsed,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmUsed) {
        if (quota == null || quota.relaxedTotalLimit <= 0) {
            return 0;
        }
        int daytimeRemaining = computeDaytimeRelaxedRemaining(quota, largeUsed, shortUsed);
        if (!inEveningCap) {
            return daytimeRemaining;
        }
        if (Math.max(0, postEightPmUsed) >= 1) {
            return 0;
        }
        return Math.min(1, daytimeRemaining);
    }

    /** 免答题时长：宽松版取当前所选槽位的时长、严格版固定 2 分钟。 */
    public int getLeisureDurationMinutes(LeisureMode mode) {
        if (mode == LeisureMode.RELAXED) {
            RelaxedSlot effectiveSlot = resolveEffectiveRelaxedSlotForNow();
            return getRelaxedSlotMinutes(effectiveSlot);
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
     * 保存宽松版当前选中的槽位（大档 1 / 大档 2 / 小档）。
     */
    public void setSelectedRelaxedSlot(RelaxedSlot slot) {
        if (slot == null) {
            throw new IllegalArgumentException("宽松版槽位不能为 null");
        }
        mmkv.putString(KEY_LEISURE_RELAXED_SELECTED_SLOT, slot.name()).commit();
    }

    /** 宽松版当前选中的槽位，默认大档 1。 */
    public RelaxedSlot getSelectedRelaxedSlot() {
        String value = mmkv.getString(
                KEY_LEISURE_RELAXED_SELECTED_SLOT, RelaxedSlot.LARGE_1.name());
        return RelaxedSlot.fromName(value);
    }

    /** 宽松版指定槽位的豁免时长，取值收敛在该槽位允许区间内。 */
    public int getRelaxedSlotMinutes(RelaxedSlot slot) {
        return slot.clampMinutes(mmkv.getInt(slot.minutesKey, slot.defaultMinutes));
    }

    /** 保存宽松版指定槽位的豁免时长；超出允许区间时按边界收敛，并同步收敛已存的窗口时长。 */
    public void setRelaxedSlotMinutes(RelaxedSlot slot, int minutes) {
        int clampedBase = slot.clampMinutes(minutes);
        android.content.SharedPreferences.Editor editor = mmkv.putInt(slot.minutesKey, clampedBase);
        if (mmkv.contains(slot.windowMinutesKey)) {
            int storedWindow = mmkv.getInt(slot.windowMinutesKey, slot.defaultWindowMinutes);
            int clampedWindow = slot.clampWindowMinutes(storedWindow, clampedBase);
            if (storedWindow != clampedWindow) {
                editor.putInt(slot.windowMinutesKey, clampedWindow);
            }
        }
        editor.commit();
    }

    /** 宽松版指定槽位配置的时长模式（未配置时取该槽位默认模式）。 */
    public RelaxedDurationMode getRelaxedSlotDurationMode(RelaxedSlot slot) {
        return RelaxedDurationMode.fromPreferenceValue(
                mmkv.getString(slot.modeKey, slot.defaultDurationMode.preferenceValue));
    }

    /** 保存宽松版指定槽位配置的时长模式。 */
    public void setRelaxedSlotDurationMode(RelaxedSlot slot, RelaxedDurationMode mode) {
        RelaxedDurationMode safeMode = mode != null ? mode : slot.defaultDurationMode;
        mmkv.putString(slot.modeKey, safeMode.preferenceValue).commit();
    }

    /** 宽松版指定槽位的窗口累计总时长（分钟），区间收敛在 [该槽位当前基准时长, 该槽位窗口上限（大档 90 / 小档 60）]。 */
    public int getRelaxedSlotWindowMinutes(RelaxedSlot slot) {
        int baseMinutes = getRelaxedSlotMinutes(slot);
        return slot.clampWindowMinutes(
                mmkv.getInt(slot.windowMinutesKey, slot.defaultWindowMinutes), baseMinutes);
    }

    /** 保存宽松版指定槽位的窗口累计总时长（分钟），区间收敛在 [该槽位当前基准时长, 该槽位窗口上限（大档 90 / 小档 60）]。 */
    public void setRelaxedSlotWindowMinutes(RelaxedSlot slot, int windowMinutes) {
        int baseMinutes = getRelaxedSlotMinutes(slot);
        mmkv.putInt(slot.windowMinutesKey, slot.clampWindowMinutes(windowMinutes, baseMinutes))
                .commit();
    }

    /** 返回宽松版指定槽位在免答题主界面展示的生效信息摘要。 */
    public String getRelaxedSlotSummaryText(RelaxedSlot slot) {
        return formatRelaxedSlotSummary(
                getRelaxedSlotMinutes(slot),
                getRelaxedSlotDurationMode(slot),
                getRelaxedSlotWindowMinutes(slot));
    }

    static String formatRelaxedSlotSummary(
            int minutes, RelaxedDurationMode mode, int windowMinutes) {
        if (mode == RelaxedDurationMode.WINDOW_ACCUMULATED) {
            return minutes + "分钟 · 弹性" + windowMinutes + "分钟";
        }
        return minutes + "分钟 · 连续计时";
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

    /**
     * 当前宽松版「窗口累计」会话距到期的真实墙钟毫秒数：
     * 目标 APP 内原速扣减态返回剩余可用时长，离开减速扣减态返回剩余窗口时长；非该模式或已结束时返回 0。
     */
    public long getRelaxedWindowExpiryDelayMillis() {
        synchronized (LeisureTimeManager.class) {
            if (getActiveRelaxedDurationMode() != RelaxedDurationMode.WINDOW_ACCUMULATED) {
                return 0L;
            }
            long now = System.currentTimeMillis();
            long remainingQuota = getWindowAccumulatedRemainingMillisAt(now);
            if (remainingQuota <= 0L) {
                return 0L;
            }
            long accumSince = mmkv.getLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L);
            if (accumSince > 0L) {
                return remainingQuota;
            }
            long windowEndAt = mmkv.getLong(KEY_LEISURE_WINDOW_END_AT, 0L);
            long maxWindowMs = mmkv.getLong(KEY_LEISURE_WINDOW_MAX_MS, 0L);
            return Math.min(Math.max(0L, windowEndAt - now), maxWindowMs);
        }
    }

    /**
     * 计算免答题倒计时距离下一次 UI 显示秒数变化（或到期）所需的真实墙钟延迟（毫秒），
     * 收敛在 {@code [50ms, maxDelayMillis]}；当前无活跃倒计时时返回 0。
     */
    public long getNextCountdownRefreshDelayMillis(long maxDelayMillis) {
        long safeMax = Math.max(MIN_COUNTDOWN_REFRESH_DELAY_MS, maxDelayMillis);
        synchronized (LeisureTimeManager.class) {
            long now = System.currentTimeMillis();
            if (getActiveRelaxedDurationMode() == RelaxedDurationMode.WINDOW_ACCUMULATED) {
                long remainingQuota = getWindowAccumulatedRemainingMillisAt(now);
                if (remainingQuota > 0L) {
                    long accumSince = mmkv.getLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L);
                    long delayMs;
                    if (accumSince > 0L) {
                        delayMs = computeLinearNextSecondDelayMillis(remainingQuota);
                    } else {
                        long windowEndAt = mmkv.getLong(KEY_LEISURE_WINDOW_END_AT, 0L);
                        long maxWindowMs = mmkv.getLong(KEY_LEISURE_WINDOW_MAX_MS, 0L);
                        long storedQuota = mmkv.getLong(KEY_LEISURE_QUOTA_REMAINING_MS, 0L);
                        long maxQuotaMs = mmkv.getLong(KEY_LEISURE_QUOTA_MAX_MS, 0L);
                        long awaySince = mmkv.getLong(KEY_LEISURE_AWAY_RUNNING_SINCE, 0L);
                        long clampedWindow = Math.min(Math.max(0L, windowEndAt - now), maxWindowMs);
                        long anchorWindow = awaySince > 0L
                                ? Math.min(Math.max(0L, windowEndAt - awaySince), maxWindowMs)
                                : clampedWindow;
                        long clampedStoredQuota = Math.min(storedQuota, maxQuotaMs);
                        delayMs = computeAwayNextSecondDelayMillis(
                                clampedStoredQuota, anchorWindow, clampedWindow, remainingQuota);
                    }
                    return clampCountdownRefreshDelay(delayMs, safeMax);
                }
            }
            long remainingMillis = getMaxLeisureTimeRemainingMillis();
            if (remainingMillis <= 0L) {
                return 0L;
            }
            return clampCountdownRefreshDelay(
                    computeLinearNextSecondDelayMillis(remainingMillis), safeMax);
        }
    }

    private static long clampCountdownRefreshDelay(long delayMs, long maxDelayMillis) {
        if (delayMs <= 0L) {
            return maxDelayMillis;
        }
        return Math.min(maxDelayMillis, Math.max(MIN_COUNTDOWN_REFRESH_DELAY_MS, delayMs));
    }

    static long computeLinearNextSecondDelayMillis(long remainingMs) {
        if (remainingMs <= 0L) {
            return 0L;
        }
        long currentSeconds = remainingMs / 1000L;
        if (currentSeconds <= 0L) {
            return remainingMs + COUNTDOWN_BOUNDARY_CUSHION_MS;
        }
        return (remainingMs % 1000L) + COUNTDOWN_BOUNDARY_CUSHION_MS;
    }

    static long computeAwayNextSecondDelayMillis(
            long anchorQuotaMs,
            long anchorWindowRemainingMs,
            long currentWindowRemainingMs,
            long currentQuotaMs) {
        if (currentQuotaMs <= 0L
                || anchorQuotaMs <= 0L
                || anchorWindowRemainingMs <= 0L
                || currentWindowRemainingMs <= 0L) {
            return 0L;
        }
        long currentSeconds = currentQuotaMs / 1000L;
        if (currentSeconds <= 0L) {
            return currentWindowRemainingMs + COUNTDOWN_BOUNDARY_CUSHION_MS;
        }
        long effectiveAnchorQuota = Math.min(anchorQuotaMs, anchorWindowRemainingMs);
        long thresholdMs = currentSeconds * 1000L;
        long targetWindowRemaining =
                ((thresholdMs - 1L) * anchorWindowRemainingMs) / effectiveAnchorQuota;
        long wallClockDelay = Math.max(0L, currentWindowRemainingMs - targetWindowRemaining);
        return wallClockDelay + COUNTDOWN_BOUNDARY_CUSHION_MS;
    }

    /** 将受控 APP 包名记入本次「窗口累计」会话的已解禁集合（去重），并刷新最后停留冷却起点。 */
    public void recordWindowLeisureAppUnlocked(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        synchronized (LeisureTimeManager.class) {
            if (!isRelaxedWindowAccumulatedActive()) {
                return;
            }
            long now = System.currentTimeMillis();
            long existingCooldown = mmkv.getLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, 0L);
            long updatedCooldown = computeUpdatedCooldownUntil(existingCooldown, now, now);
            String existing = mmkv.getString(KEY_LEISURE_UNLOCKED_PACKAGES, "");
            boolean packageExists = containsPackage(existing, packageName);
            boolean cooldownChanged = updatedCooldown != existingCooldown;
            if (packageExists && !cooldownChanged) {
                return;
            }
            android.content.SharedPreferences.Editor editor = mmkv.edit();
            if (!packageExists) {
                String updated = (existing == null || existing.isEmpty())
                        ? packageName
                        : existing + "\n" + packageName;
                editor.putString(KEY_LEISURE_UNLOCKED_PACKAGES, updated);
            }
            if (cooldownChanged) {
                editor.putLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, updatedCooldown);
            }
            editor.commit();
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
     * 置为 {@code true} 时结算离开段耗时并切入原速（1x）累计；
     * 置为 {@code false} 时结算目标 APP 内耗时并切入离开减速（剩余可用时长 / 剩余窗口时长）倒计时，
     * 并在进出已解禁目标 APP 的边界同步推进弹性计时的 3 小时冷却起算时刻。
     */
    public void setWindowLeisureAccumulating(boolean accumulating) {
        synchronized (LeisureTimeManager.class) {
            if (getActiveRelaxedDurationMode() != RelaxedDurationMode.WINDOW_ACCUMULATED) {
                return;
            }
            long now = System.currentTimeMillis();
            long currentQuota = getWindowAccumulatedRemainingMillisAt(now);
            if (currentQuota <= 0L) {
                return;
            }
            long accumSince = mmkv.getLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L);
            long awaySince = mmkv.getLong(KEY_LEISURE_AWAY_RUNNING_SINCE, 0L);
            if (accumulating) {
                if (accumSince > 0L) {
                    return;
                }
                long existingCooldown = mmkv.getLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, 0L);
                long updatedCooldown = computeUpdatedCooldownUntil(existingCooldown, now, now);
                mmkv.putLong(KEY_LEISURE_QUOTA_REMAINING_MS, currentQuota)
                        .putLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, now)
                        .putLong(KEY_LEISURE_AWAY_RUNNING_SINCE, 0L)
                        .putLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, updatedCooldown)
                        .commit();
                return;
            }
            if (accumSince <= 0L && awaySince > 0L) {
                return;
            }
            android.content.SharedPreferences.Editor editor = mmkv.edit()
                    .putLong(KEY_LEISURE_QUOTA_REMAINING_MS, currentQuota)
                    .putLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L)
                    .putLong(KEY_LEISURE_AWAY_RUNNING_SINCE, now);
            if (accumSince > 0L) {
                long existingCooldown = mmkv.getLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, 0L);
                long updatedCooldown = computeUpdatedCooldownUntil(existingCooldown, now, now);
                editor.putLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, updatedCooldown);
            }
            editor.commit();
        }
    }

    /**
     * 计算弹性计时在目标 APP 内停留直至到期结算时的实际最后停留时刻，
     * 收敛至 {@code min(now, max(runningSince, min(windowEndAt, runningSince + clampedStoredQuotaMs)))}。
     */
    static long resolveWindowInAppLastStayMillis(
            long now, long windowEndAt, long runningSince, long clampedStoredQuotaMs) {
        if (runningSince <= 0L) {
            return 0L;
        }
        if (now <= runningSince) {
            return now;
        }
        long quotaEndAt = runningSince + Math.max(0L, clampedStoredQuotaMs);
        long sessionEndWhileInApp = windowEndAt > 0L
                ? Math.min(windowEndAt, quotaEndAt)
                : quotaEndAt;
        return Math.min(now, Math.max(runningSince, sessionEndWhileInApp));
    }

    /**
     * 按最后停留时刻单调推进 3 小时触发冷却截止时间戳，并处理系统时钟回拨钳制。
     */
    static long computeUpdatedCooldownUntil(
            long existingCooldownUntil, long lastStayMillis, long now) {
        if (lastStayMillis <= 0L) {
            return existingCooldownUntil;
        }
        long maxAllowedUntil = now + RELAXED_TRIGGER_COOLDOWN_MILLIS;
        long candidateUntil = Math.min(
                maxAllowedUntil, lastStayMillis + RELAXED_TRIGGER_COOLDOWN_MILLIS);
        if (existingCooldownUntil > maxAllowedUntil + CLOCK_ROLLBACK_TOLERANCE_MS) {
            return maxAllowedUntil;
        }
        return Math.max(existingCooldownUntil, candidateUntil);
    }

    private void advanceCooldownFromInAppStay(
            long now, long windowEndAt, long runningSince, long clampedStoredQuotaMs) {
        long lastStayAt = resolveWindowInAppLastStayMillis(
                now, windowEndAt, runningSince, clampedStoredQuotaMs);
        long existingCooldown = mmkv.getLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, 0L);
        long updatedCooldown = computeUpdatedCooldownUntil(existingCooldown, lastStayAt, now);
        if (updatedCooldown != existingCooldown) {
            mmkv.putLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, updatedCooldown).commit();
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
        boolean inEveningCap = DateUtils.isInEveningQuotaCapWindow(nowMillis);
        int postUsed = (inEveningCap && isEightPmSettledOn(quotaDate))
                ? mmkv.getInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0) : 0;
        return computeLargeRemaining(
                quota,
                getLargeUsedCountOn(quotaDate),
                getShortUsedCountOn(quotaDate),
                inEveningCap,
                postUsed);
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

    /** 宽松版指定槽位今日是否可用（受当日时段配额、单槽位使用状态与晚间收敛约束）。 */
    public boolean isRelaxedSlotAvailableToday(RelaxedSlot slot) {
        return isRelaxedSlotAvailableAt(slot, System.currentTimeMillis());
    }

    private boolean isRelaxedSlotAvailableAt(RelaxedSlot slot, long nowMillis) {
        DailyLeisureQuota quota = getDailyQuota(nowMillis);
        String quotaDate = DateUtils.getQuotaDate(nowMillis);
        boolean inEveningCap = DateUtils.isInEveningQuotaCapWindow(nowMillis);
        int postUsed = (inEveningCap && isEightPmSettledOn(quotaDate))
                ? mmkv.getInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0) : 0;
        return isRelaxedSlotAvailable(
                quota,
                slot,
                isLarge1UsedOn(quotaDate),
                isLarge2UsedOn(quotaDate),
                getShortUsedCountOn(quotaDate),
                inEveningCap,
                postUsed);
    }

    static boolean isRelaxedSlotAvailable(
            DailyLeisureQuota quota,
            RelaxedSlot slot,
            boolean large1Used,
            boolean large2Used,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmShortUsed) {
        if (slot == null) {
            return false;
        }
        int largeUsed = (large1Used ? 1 : 0) + (large2Used ? 1 : 0);
        if (computeTotalRelaxedRemaining(quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed) <= 0) {
            return false;
        }
        if (slot == RelaxedSlot.LARGE_1) {
            return !large1Used && computeLargeRemaining(
                    quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed) > 0;
        }
        if (slot == RelaxedSlot.LARGE_2) {
            return !large2Used && computeLargeRemaining(
                    quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed) > 0;
        }
        return computeShortRemaining(quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed) > 0;
    }

    /**
     * 返回宽松版某槽位右侧的状态提示文案（"已用"）；可用或总池已用尽时返回空字符串。
     */
    public String getRelaxedSlotStatusHintToday(RelaxedSlot slot) {
        if (slot == null) {
            return "";
        }
        long now = System.currentTimeMillis();
        DailyLeisureQuota quota = getDailyQuota(now);
        String quotaDate = DateUtils.getQuotaDate(now);
        boolean inEveningCap = DateUtils.isInEveningQuotaCapWindow(now);
        int postUsed = (inEveningCap && isEightPmSettledOn(quotaDate))
                ? mmkv.getInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0) : 0;
        return resolveRelaxedSlotStatusHint(
                quota,
                slot,
                isLarge1UsedOn(quotaDate),
                isLarge2UsedOn(quotaDate),
                getShortUsedCountOn(quotaDate),
                inEveningCap,
                postUsed);
    }

    static String resolveRelaxedSlotStatusHint(
            DailyLeisureQuota quota,
            RelaxedSlot slot,
            boolean large1Used,
            boolean large2Used,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmShortUsed) {
        if (slot == null) {
            return "";
        }
        int largeUsed = (large1Used ? 1 : 0) + (large2Used ? 1 : 0);
        int totalRemaining = computeTotalRelaxedRemaining(
                quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed);
        if (totalRemaining <= 0) {
            return "";
        }
        if (isRelaxedSlotAvailable(
                quota, slot, large1Used, large2Used, shortUsed, inEveningCap, postEightPmShortUsed)) {
            return "";
        }
        return "已用";
    }

    /** 获取宽松版免答题余次行的当前展示信息（含 20 点后晚间限 1 次与共享池任选提示）。 */
    public RelaxedRemainingDisplay getRelaxedRemainingDisplayToday() {
        long now = System.currentTimeMillis();
        DailyLeisureQuota quota = getDailyQuota(now);
        String quotaDate = DateUtils.getQuotaDate(now);
        boolean inEveningCap = DateUtils.isInEveningQuotaCapWindow(now);
        int postUsed = (inEveningCap && isEightPmSettledOn(quotaDate))
                ? mmkv.getInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0) : 0;
        return resolveRelaxedRemainingDisplay(
                quota,
                isLarge1UsedOn(quotaDate),
                isLarge2UsedOn(quotaDate),
                getShortUsedCountOn(quotaDate),
                inEveningCap,
                postUsed);
    }

    static RelaxedRemainingDisplay resolveRelaxedRemainingDisplay(
            DailyLeisureQuota quota,
            boolean large1Used,
            boolean large2Used,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmUsed) {
        int dailyLimit = quota != null ? quota.getRelaxedTotalLimit() : 0;
        int largeUsed = (large1Used ? 1 : 0) + (large2Used ? 1 : 0);
        int daytimeRemaining = computeDaytimeRelaxedRemaining(quota, largeUsed, shortUsed);
        int totalRemaining = computeTotalRelaxedRemaining(
                quota, largeUsed, shortUsed, inEveningCap, postEightPmUsed);
        int availableSlots = 0;
        for (RelaxedSlot slot : RelaxedSlot.values()) {
            if (isRelaxedSlotAvailable(
                    quota, slot, large1Used, large2Used, shortUsed, inEveningCap, postEightPmUsed)) {
                availableSlots++;
            }
        }
        boolean eveningCapped = inEveningCap && daytimeRemaining > totalRemaining;
        boolean eveningExhausted = eveningCapped && totalRemaining <= 0;
        String baseText = "剩余 " + totalRemaining + "/" + dailyLimit + " 次";
        String suffixText;
        if (dailyLimit <= 0) {
            suffixText = "";
        } else if (eveningCapped && totalRemaining > 0) {
            suffixText = "20点后限1次，任选1档";
        } else if (eveningCapped) {
            suffixText = "20点后限1次，已用完";
        } else if (totalRemaining > 0 && availableSlots > totalRemaining) {
            suffixText = "任选" + totalRemaining + "档";
        } else {
            suffixText = "";
        }
        return new RelaxedRemainingDisplay(
                totalRemaining, dailyLimit, baseText, suffixText, eveningCapped, eveningExhausted);
    }

    /**
     * 晚间（20:00 ~ 次日 03:00）的宽松休闲额度实时结算（非破坏性，不覆写日间已用次数）。
     * 晚间窗口内若剩余超过 1 次则收敛为最多 1 次，且未使用的槽位均可自由选择。
     *
     * @return 本次调用是否新执行了当前额度日的晚间结算
     */
    public boolean settleAfterEightPmQuota() {
        synchronized (LeisureTimeManager.class) {
            long now = System.currentTimeMillis();
            String quotaDate = DateUtils.getQuotaDate(now);
            if (!DateUtils.isInEveningQuotaCapWindow(now) || isEightPmSettledOn(quotaDate)) {
                return false;
            }
            ensureEightPmRelaxedSettled(quotaDate);
            return true;
        }
    }

    private void ensureEightPmRelaxedSettled(String quotaDate) {
        synchronized (LeisureTimeManager.class) {
            if (quotaDate.equals(mmkv.getString(KEY_LEISURE_EIGHT_PM_SETTLED_DATE, ""))) {
                return;
            }
            mmkv.putString(KEY_LEISURE_EIGHT_PM_SETTLED_DATE, quotaDate)
                    .putInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0)
                    .commit();
        }
    }

    private boolean isEightPmSettledOn(String quotaDate) {
        return quotaDate.equals(mmkv.getString(KEY_LEISURE_EIGHT_PM_SETTLED_DATE, ""));
    }

    public RelaxedSlot resolveEffectiveRelaxedSlotForNow() {
        return resolveEffectiveRelaxedSlotAt(getSelectedRelaxedSlot(), System.currentTimeMillis());
    }

    private RelaxedSlot resolveEffectiveRelaxedSlotAt(RelaxedSlot preferred, long nowMillis) {
        DailyLeisureQuota quota = getDailyQuota(nowMillis);
        String quotaDate = DateUtils.getQuotaDate(nowMillis);
        boolean inEveningCap = DateUtils.isInEveningQuotaCapWindow(nowMillis);
        int postUsed = (inEveningCap && isEightPmSettledOn(quotaDate))
                ? mmkv.getInt(KEY_LEISURE_POST_EIGHT_PM_SHORT_USED, 0) : 0;
        return resolveEffectiveRelaxedSlot(
                quota,
                preferred != null ? preferred : getSelectedRelaxedSlot(),
                isLarge1UsedOn(quotaDate),
                isLarge2UsedOn(quotaDate),
                getShortUsedCountOn(quotaDate),
                inEveningCap,
                postUsed);
    }

    static RelaxedSlot resolveEffectiveRelaxedSlot(
            DailyLeisureQuota quota,
            RelaxedSlot preferred,
            boolean large1Used,
            boolean large2Used,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmShortUsed) {
        RelaxedSlot candidate = preferred != null ? preferred : RelaxedSlot.LARGE_1;
        if (isRelaxedSlotAvailable(
                quota, candidate, large1Used, large2Used, shortUsed, inEveningCap, postEightPmShortUsed)) {
            return candidate;
        }
        for (RelaxedSlot slot : RelaxedSlot.values()) {
            if (isRelaxedSlotAvailable(
                    quota, slot, large1Used, large2Used, shortUsed, inEveningCap, postEightPmShortUsed)) {
                return slot;
            }
        }
        return candidate;
    }

    private boolean isLarge1UsedOn(String quotaDate) {
        return isQuotaDateMatched(KEY_LEISURE_LAST_USED_DATE, quotaDate)
                && mmkv.getBoolean(KEY_LEISURE_RELAXED_LARGE_1_USED, false);
    }

    private boolean isLarge2UsedOn(String quotaDate) {
        return isQuotaDateMatched(KEY_LEISURE_LAST_USED_DATE, quotaDate)
                && mmkv.getBoolean(KEY_LEISURE_RELAXED_LARGE_2_USED, false);
    }

    private int getLargeUsedCountOn(String quotaDate) {
        return (isLarge1UsedOn(quotaDate) ? 1 : 0) + (isLarge2UsedOn(quotaDate) ? 1 : 0);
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
     * 跨额度日（凌晨 03:00）后把各槽位已用标记与次数一起清零，并把共用的日期推进到当前额度日。
     * 必须在写入任一槽位使用状态前调用：各槽位共用一个日期 key，若只清写入槽位，
     * 其他槽位上一额度日的残留值会随日期推进被当成今日已用，凭空少掉次数。
     */
    private void rolloverRelaxedCountsIfNewDay(String quotaDate) {
        if (isQuotaDateMatched(KEY_LEISURE_LAST_USED_DATE, quotaDate)) {
            return;
        }
        mmkv.putBoolean(KEY_LEISURE_RELAXED_LARGE_1_USED, false)
                .putBoolean(KEY_LEISURE_RELAXED_LARGE_2_USED, false)
                .putInt(KEY_LEISURE_RELAXED_LARGE_USED, 0)
                .putInt(KEY_LEISURE_RELAXED_SHORT_USED, 0)
                .putString(KEY_LEISURE_LAST_USED_DATE, quotaDate)
                .commit();
    }

    public boolean isRelaxedTriggerCoolingDown() {
        return getRelaxedTriggerCooldownRemainingMillis() > 0;
    }

    public long getRelaxedTriggerCooldownRemainingMillis() {
        synchronized (LeisureTimeManager.class) {
            long now = System.currentTimeMillis();
            if (getActiveRelaxedDurationMode() == RelaxedDurationMode.WINDOW_ACCUMULATED) {
                long remainingQuota = getWindowAccumulatedRemainingMillisAt(now);
                if (remainingQuota > 0L
                        && mmkv.getLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L) > 0L) {
                    long existingCooldown = mmkv.getLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, 0L);
                    long updatedCooldown = computeUpdatedCooldownUntil(existingCooldown, now, now);
                    if (updatedCooldown != existingCooldown) {
                        mmkv.putLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, updatedCooldown).commit();
                    }
                    return RELAXED_TRIGGER_COOLDOWN_MILLIS;
                }
            }
            long cooldownUntil = mmkv.getLong(KEY_LEISURE_RELAXED_COOLDOWN_UNTIL, 0L);
            if (cooldownUntil <= 0L) {
                return 0L;
            }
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
     * 尝试将指定宽松版槽位设为待触发状态（会原子覆盖已有的严格版或其他宽松版槽位待触发状态）。
     */
    public boolean tryArmRelaxedSlot(RelaxedSlot slot) {
        if (slot == null) {
            return false;
        }
        synchronized (LeisureTimeManager.class) {
            if (!scheduleManager.isAntiAddictionActiveNow()) {
                return false;
            }
            if (isAnyLeisureTimeActive()) {
                return false;
            }
            if (isRelaxedTriggerCoolingDown()) {
                return false;
            }
            if (!isRelaxedSlotAvailableToday(slot)) {
                return false;
            }
            mmkv.putString(KEY_LEISURE_RELAXED_SELECTED_SLOT, slot.name())
                    .putString(KEY_LEISURE_ARMED_MODE, LeisureMode.RELAXED.preferenceValue)
                    .putBoolean(KEY_LEISURE_ARMED, true)
                    .commit();
            return true;
        }
    }

    /**
     * 返回当前待触发的宽松版槽位；若未处于宽松版待触发或无可用槽位则返回 {@code null}。
     */
    public RelaxedSlot getArmedRelaxedSlot() {
        if (!isLeisureTimeArmed(LeisureMode.RELAXED)) {
            return null;
        }
        RelaxedSlot selected = getSelectedRelaxedSlot();
        if (isRelaxedSlotAvailableToday(selected)) {
            return selected;
        }
        RelaxedSlot fallback = resolveEffectiveRelaxedSlotForNow();
        return isRelaxedSlotAvailableToday(fallback) ? fallback : null;
    }

    /**
     * 返回当前正在进行中的宽松版槽位；未处于宽松版进行中时返回 {@code null}。
     */
    public RelaxedSlot getActiveRelaxedSlot() {
        if (!isLeisureTimeActive(LeisureMode.RELAXED)) {
            return null;
        }
        String stored = mmkv.getString(KEY_LEISURE_ACTIVE_RELAXED_SLOT, null);
        if (stored != null && !stored.isEmpty()) {
            return RelaxedSlot.fromName(stored);
        }
        return getSelectedRelaxedSlot();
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
     * 首次关闭悬浮窗时正式开始全局休闲解禁，并只消耗一次所选槽位额度。
     *
     * @return 成功触发的模式；非生效时段、没有待触发模式或所选槽位不可用时返回 null
     */
    public LeisureMode activateLeisureTimeForClose(RelaxedSlot slot) {
        return activateLeisureTimeForClose(slot, null);
    }

    /**
     * 首次关闭悬浮窗时正式开始全局休闲解禁，并只消耗一次所选槽位额度。
     *
     * @param slot                   宽松版选中的槽位；严格版时传 null
     * @param initialUnlockedPackage 窗口累计模式下首个触发关闭的受控 APP 包名
     * @return 成功触发的模式；非生效时段、没有待触发模式或所选槽位不可用时返回 null
     */
    public LeisureMode activateLeisureTimeForClose(
            RelaxedSlot slot, String initialUnlockedPackage) {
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
                return activateRelaxedLeisure(slot, initialUnlockedPackage);
            }
            return activateStrictLeisure();
        }
    }

    private LeisureMode activateRelaxedLeisure(RelaxedSlot slot, String initialUnlockedPackage) {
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
        RelaxedSlot effectiveSlot = resolveEffectiveRelaxedSlotAt(slot, now);
        if (!isRelaxedSlotAvailableAt(effectiveSlot, now)) {
            mmkv.putBoolean(KEY_LEISURE_ARMED, false).commit();
            return null;
        }

        if (inEveningCap) {
            // 晚间首次未先打开主界面直接触发时，先落库当前额度日的晚间结算日期，避免后续计数被重置或读回 0
            ensureEightPmRelaxedSettled(quotaDate);
        }
        rolloverRelaxedCountsIfNewDay(quotaDate);
        int durationMinutes = getRelaxedSlotMinutes(effectiveSlot);
        RelaxedDurationMode durationMode = getRelaxedSlotDurationMode(effectiveSlot);
        android.content.SharedPreferences.Editor editor = mmkv.edit()
                .putString(KEY_LEISURE_ACTIVE_DURATION_MODE, durationMode.preferenceValue)
                .putString(KEY_LEISURE_ACTIVE_RELAXED_SLOT, effectiveSlot.name())
                .putLong(
                        KEY_LEISURE_RELAXED_COOLDOWN_UNTIL,
                        now + RELAXED_TRIGGER_COOLDOWN_MILLIS)
                .putBoolean(KEY_LEISURE_ARMED, false);
        if (effectiveSlot == RelaxedSlot.LARGE_1) {
            int newLargeUsed = 1 + (mmkv.getBoolean(KEY_LEISURE_RELAXED_LARGE_2_USED, false) ? 1 : 0);
            editor.putBoolean(KEY_LEISURE_RELAXED_LARGE_1_USED, true)
                    .putInt(KEY_LEISURE_RELAXED_LARGE_USED, newLargeUsed);
        } else if (effectiveSlot == RelaxedSlot.LARGE_2) {
            int newLargeUsed = (mmkv.getBoolean(KEY_LEISURE_RELAXED_LARGE_1_USED, false) ? 1 : 0) + 1;
            editor.putBoolean(KEY_LEISURE_RELAXED_LARGE_2_USED, true)
                    .putInt(KEY_LEISURE_RELAXED_LARGE_USED, newLargeUsed);
        } else {
            int shortUsedCount = mmkv.getInt(KEY_LEISURE_RELAXED_SHORT_USED, 0);
            editor.putInt(KEY_LEISURE_RELAXED_SHORT_USED, shortUsedCount + 1);
        }
        if (durationMode == RelaxedDurationMode.WINDOW_ACCUMULATED) {
            int windowMinutes = getRelaxedSlotWindowMinutes(effectiveSlot);
            long quotaMs = durationMinutes * 60_000L;
            long windowMs = windowMinutes * 60_000L;
            editor.putLong(KEY_LEISURE_ACTIVE_UNTIL, 0L)
                    .putLong(KEY_LEISURE_WINDOW_END_AT, now + windowMs)
                    .putLong(KEY_LEISURE_WINDOW_MAX_MS, windowMs)
                    .putLong(KEY_LEISURE_QUOTA_REMAINING_MS, quotaMs)
                    .putLong(KEY_LEISURE_QUOTA_MAX_MS, quotaMs)
                    .putLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, now)
                    .putLong(KEY_LEISURE_AWAY_RUNNING_SINCE, 0L)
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
                    .putLong(KEY_LEISURE_AWAY_RUNNING_SINCE, 0L)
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
                : RelaxedSlot.LARGE_1.getMaxMinutes()) * 60_000L;
        if (remaining > maxAllowedMs + CLOCK_ROLLBACK_TOLERANCE_MS) {
            // 系统时间回拨/先调快再回调时立即失效，避免免答题无限期延续
            mmkv.putLong(key, 0L).commit();
            return 0L;
        }
        return Math.min(remaining, maxAllowedMs);
    }

    private long getWindowAccumulatedRemainingMillisAt(long now) {
        synchronized (LeisureTimeManager.class) {
            long windowEndAt = mmkv.getLong(KEY_LEISURE_WINDOW_END_AT, 0L);
            long maxWindowMs = mmkv.getLong(KEY_LEISURE_WINDOW_MAX_MS, 0L);
            long storedQuota = mmkv.getLong(KEY_LEISURE_QUOTA_REMAINING_MS, 0L);
            long maxQuotaMs = mmkv.getLong(KEY_LEISURE_QUOTA_MAX_MS, 0L);
            long runningSince = mmkv.getLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L);
            long awaySince = mmkv.getLong(KEY_LEISURE_AWAY_RUNNING_SINCE, 0L);
            if (windowEndAt <= 0L && storedQuota <= 0L && runningSince <= 0L && awaySince <= 0L) {
                return 0L;
            }
            long hardMaxWindowMs = RELAXED_WINDOW_MAX_MINUTES * 60_000L;
            if (windowEndAt <= 0L
                    || maxWindowMs <= 0L
                    || maxWindowMs > hardMaxWindowMs
                    || storedQuota <= 0L
                    || maxQuotaMs <= 0L
                    || maxQuotaMs > hardMaxWindowMs) {
                clearWindowAccumulatedSession();
                return 0L;
            }
            long windowRemaining = windowEndAt - now;
            if (windowRemaining > maxWindowMs + CLOCK_ROLLBACK_TOLERANCE_MS
                    || storedQuota > maxQuotaMs + CLOCK_ROLLBACK_TOLERANCE_MS) {
                clearWindowAccumulatedSession();
                return 0L;
            }
            long clampedStoredQuota = Math.min(storedQuota, maxQuotaMs);
            if (windowRemaining <= 0L) {
                if (runningSince > 0L && now >= runningSince - CLOCK_ROLLBACK_TOLERANCE_MS) {
                    advanceCooldownFromInAppStay(
                            now, windowEndAt, runningSince, clampedStoredQuota);
                }
                clearWindowAccumulatedSession();
                return 0L;
            }
            long clampedWindowRemaining = Math.min(windowRemaining, maxWindowMs);
            if (runningSince > 0L) {
                if (now < runningSince - CLOCK_ROLLBACK_TOLERANCE_MS) {
                    clearWindowAccumulatedSession();
                    return 0L;
                }
                long quotaRemaining = clampedStoredQuota - Math.max(0L, now - runningSince);
                if (quotaRemaining <= 0L) {
                    advanceCooldownFromInAppStay(
                            now, windowEndAt, runningSince, clampedStoredQuota);
                    clearWindowAccumulatedSession();
                    return 0L;
                }
                return Math.min(Math.min(quotaRemaining, maxQuotaMs), clampedWindowRemaining);
            }
            if (awaySince > 0L) {
                if (now < awaySince - CLOCK_ROLLBACK_TOLERANCE_MS) {
                    clearWindowAccumulatedSession();
                    return 0L;
                }
                long anchorWindowRemaining = windowEndAt - awaySince;
                if (anchorWindowRemaining <= 0L
                        || anchorWindowRemaining > maxWindowMs + CLOCK_ROLLBACK_TOLERANCE_MS) {
                    clearWindowAccumulatedSession();
                    return 0L;
                }
                long quotaRemaining = computeAwayQuotaRemainingMillis(
                        clampedStoredQuota,
                        Math.min(anchorWindowRemaining, maxWindowMs),
                        clampedWindowRemaining);
                if (quotaRemaining <= 0L) {
                    clearWindowAccumulatedSession();
                    return 0L;
                }
                return Math.min(Math.min(quotaRemaining, maxQuotaMs), clampedWindowRemaining);
            }
            // 兼容升级前遗留的暂停态会话：从当前时刻平滑转入离开减速倒计时
            long migratedQuota = Math.min(clampedStoredQuota, clampedWindowRemaining);
            mmkv.putLong(KEY_LEISURE_QUOTA_REMAINING_MS, migratedQuota)
                    .putLong(KEY_LEISURE_AWAY_RUNNING_SINCE, now)
                    .commit();
            return migratedQuota;
        }
    }

    static long computeAwayQuotaRemainingMillis(
            long anchorQuotaMs, long anchorWindowRemainingMs, long currentWindowRemainingMs) {
        if (anchorQuotaMs <= 0L || anchorWindowRemainingMs <= 0L || currentWindowRemainingMs <= 0L) {
            return 0L;
        }
        long effectiveAnchorQuota = Math.min(anchorQuotaMs, anchorWindowRemainingMs);
        if (currentWindowRemainingMs >= anchorWindowRemainingMs) {
            return effectiveAnchorQuota;
        }
        return (effectiveAnchorQuota * currentWindowRemainingMs + anchorWindowRemainingMs - 1L)
                / anchorWindowRemainingMs;
    }

    private void clearWindowAccumulatedSession() {
        mmkv.putLong(KEY_LEISURE_WINDOW_END_AT, 0L)
                .putLong(KEY_LEISURE_WINDOW_MAX_MS, 0L)
                .putLong(KEY_LEISURE_QUOTA_REMAINING_MS, 0L)
                .putLong(KEY_LEISURE_QUOTA_MAX_MS, 0L)
                .putLong(KEY_LEISURE_ACCUM_RUNNING_SINCE, 0L)
                .putLong(KEY_LEISURE_AWAY_RUNNING_SINCE, 0L)
                .putString(KEY_LEISURE_UNLOCKED_PACKAGES, "")
                .commit();
    }

    private static String getLeisureActiveUntilKey(LeisureMode mode) {
        return mode == LeisureMode.STRICT
                ? KEY_STRICT_LEISURE_ACTIVE_UNTIL
                : KEY_LEISURE_ACTIVE_UNTIL;
    }
}
