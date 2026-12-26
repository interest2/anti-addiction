package com.book.mask.personalize;

import android.content.Context;
import android.util.Log;

import com.book.mask.util.DateUtils;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.tencent.mmkv.MMKV;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Calendar;
import java.util.List;

/**
 * 防沉迷「时段」配置与生效状态真值管理器。
 *
 * <p>基于 {@link SettingsStorage} MMKV 持久化，使用整周 {@code 7 × 1440 = 10080} 分钟位图精确判断
 * 当前是否处于生效时段、下一边界时刻、当日管控分钟数以及配置修改方向（收紧/放宽）。
 */
public class ScheduleManager {

    private static final String TAG = "ScheduleManager";

    public static final int MAX_RULES = 5;
    public static final int SHORT_SCHEDULE_MAX_MINUTES = 8 * 60;
    public static final int MEDIUM_SCHEDULE_MAX_MINUTES = 16 * 60;
    /** 放宽判定中的近期保护窗口（24 小时 = 1440 分钟）：窗口内任一受控分钟被移除仍视为放宽。 */
    public static final int LOOSENING_LOOKAHEAD_MINUTES = ScheduleRule.MINUTES_PER_DAY;

    static final int MINUTES_PER_WEEK = 7 * ScheduleRule.MINUTES_PER_DAY;
    static final String KEY_SCHEDULE_MODE_ENABLED = "schedule_mode_enabled";
    static final String KEY_SCHEDULE_RULES_JSON = "schedule_rules_json";
    static final String KEY_SCHEDULE_EVER_SUBMITTED = "schedule_ever_submitted";

    private static final Gson GSON = new Gson();
    private static final Type RULE_LIST_TYPE = new TypeToken<List<ScheduleRule>>() {}.getType();

    private final MMKV mmkv;

    public ScheduleManager(Context context) {
        this.mmkv = SettingsStorage.open();
    }

    public boolean isScheduleModeEnabled() {
        return mmkv.getBoolean(KEY_SCHEDULE_MODE_ENABLED, false);
    }

    /**
     * 当前是否实际处于「指定时段」管控（选择指定时段且至少有 1 条有效已开启规则）。
     * 若所有时段开关均已关闭，则按默认的全天管控生效。
     */
    public boolean isEffectiveScheduleModeEnabled() {
        return getCommittedConfig().hasEffectiveSchedule();
    }

    public boolean hasEverSubmitted() {
        return mmkv.getBoolean(KEY_SCHEDULE_EVER_SUBMITTED, false);
    }

    public List<ScheduleRule> getRules() {
        String raw = mmkv.getString(KEY_SCHEDULE_RULES_JSON, "[]");
        return parseRulesJson(raw);
    }

    public ScheduleConfig getCommittedConfig() {
        return new ScheduleConfig(isScheduleModeEnabled(), getRules());
    }

    /**
     * 提交并持久化时段配置。
     *
     * <p>只有当实际启用了有效指定时段（{@link ScheduleConfig#hasEffectiveSchedule()} 为 true）时，
     * 才消耗首次免门槛机会（将 {@link #KEY_SCHEDULE_EVER_SUBMITTED} 置为 true）。
     */
    public void commitConfig(ScheduleConfig config) {
        if (config == null) {
            return;
        }
        List<ScheduleRule> sanitized = sanitizeRules(config.getRules());
        boolean enableSchedule = config.isScheduleModeEnabled();
        boolean hasEffectiveSchedule = new ScheduleConfig(enableSchedule, sanitized).hasEffectiveSchedule();
        String json = GSON.toJson(sanitized);
        mmkv.putBoolean(KEY_SCHEDULE_MODE_ENABLED, enableSchedule)
                .putString(KEY_SCHEDULE_RULES_JSON, json);
        if (hasEffectiveSchedule) {
            mmkv.putBoolean(KEY_SCHEDULE_EVER_SUBMITTED, true);
        }
        mmkv.commit();
        Log.d(TAG, "已提交时段配置: modeEnabled=" + enableSchedule
                + ", rules=" + sanitized.size()
                + ", hasEffective=" + hasEffectiveSchedule
                + ", everSubmitted=" + hasEverSubmitted());
    }

    /**
     * 从备份导入时段配置。
     */
    public void applyImportedConfig(ScheduleConfig config) {
        commitConfig(config);
    }

    public boolean isAntiAddictionActiveNow() {
        return isAntiAddictionActiveAt(System.currentTimeMillis());
    }

    public boolean isAntiAddictionActiveAt(long timeMillis) {
        ScheduleConfig config = getCommittedConfig();
        if (!config.hasEffectiveSchedule()) {
            return true;
        }
        BitSet weekBits = buildWeekBitSet(config);
        return weekBits.get(weekMinuteOf(timeMillis));
    }

    public int getTodayScheduledMinutes() {
        return getTodayScheduledMinutes(System.currentTimeMillis());
    }

    public int getTodayScheduledMinutes(long timeMillis) {
        return getTodayScheduledMinutes(getCommittedConfig(), timeMillis);
    }

    public int getTodayScheduledMinutes(ScheduleConfig config, long timeMillis) {
        if (config == null || !config.hasEffectiveSchedule()) {
            return ScheduleRule.MINUTES_PER_DAY;
        }
        BitSet weekBits = buildWeekBitSet(config);
        Calendar quotaStart = DateUtils.getQuotaDayStartCalendar(timeMillis);
        int dayIdx = ScheduleRule.dayIndexFromCalendar(quotaStart.get(Calendar.DAY_OF_WEEK));
        int startWeekMinute = dayIdx * ScheduleRule.MINUTES_PER_DAY
                + DateUtils.DAILY_QUOTA_RESET_HOUR * 60;
        int activeMinutes = 0;
        for (int offset = 0; offset < ScheduleRule.MINUTES_PER_DAY; offset++) {
            if (weekBits.get((startWeekMinute + offset) % MINUTES_PER_WEEK)) {
                activeMinutes++;
            }
        }
        return activeMinutes;
    }

    /**
     * 当前是否处于时段模式且当日有效管控总时长落在 {@code [1, 480]} 分钟短时段区间内。
     */
    public boolean isShortScheduleActiveToday() {
        return isShortScheduleActiveToday(System.currentTimeMillis());
    }

    public boolean isShortScheduleActiveToday(long timeMillis) {
        if (!isEffectiveScheduleModeEnabled()) {
            return false;
        }
        int minutes = getTodayScheduledMinutes(timeMillis);
        return minutes > 0 && minutes <= SHORT_SCHEDULE_MAX_MINUTES;
    }

    /**
     * 计算下一次进入或离开防沉迷生效状态的时间戳（毫秒，对齐至整分 00 秒）。
     * 全天模式、无启用时段或整周无状态翻转时返回 {@code -1L}。
     */
    public long getNextBoundaryMillis(long nowMillis) {
        ScheduleConfig config = getCommittedConfig();
        if (!config.hasEffectiveSchedule()) {
            return -1L;
        }
        BitSet weekBits = buildWeekBitSet(config);
        int currentWeekMinute = weekMinuteOf(nowMillis);
        boolean currentActive = weekBits.get(currentWeekMinute);

        for (int offset = 1; offset <= MINUTES_PER_WEEK; offset++) {
            int candidateMinute = (currentWeekMinute + offset) % MINUTES_PER_WEEK;
            if (weekBits.get(candidateMinute) != currentActive) {
                Calendar boundary = Calendar.getInstance();
                boundary.setTimeInMillis(nowMillis);
                boundary.set(Calendar.SECOND, 0);
                boundary.set(Calendar.MILLISECOND, 0);
                boundary.add(Calendar.MINUTE, offset);
                return boundary.getTimeInMillis();
            }
        }
        return -1L;
    }

    /**
     * 判断新配置相对于旧配置是否构成「放宽」（需触发算术题验证）：
     * <ol>
     *   <li>整周有效受控总分钟数减少；或</li>
     *   <li>自当前时刻起未来 24 小时（{@link #LOOSENING_LOOKAHEAD_MINUTES} 分钟）内，
     *       存在至少 1 分钟由受保护变为不受保护。</li>
     * </ol>
     */
    public static boolean isLooseningChange(ScheduleConfig oldConfig, ScheduleConfig newConfig) {
        return isLooseningChange(oldConfig, newConfig, System.currentTimeMillis());
    }

    public static boolean isLooseningChange(ScheduleConfig oldConfig,
                                            ScheduleConfig newConfig,
                                            long nowMillis) {
        BitSet oldBits = buildWeekBitSet(oldConfig);
        BitSet newBits = buildWeekBitSet(newConfig);
        if (newBits.cardinality() < oldBits.cardinality()) {
            return true;
        }
        return hasRemovedProtectionInWindow(
                oldBits, newBits, weekMinuteOf(nowMillis), LOOSENING_LOOKAHEAD_MINUTES);
    }

    /**
     * 新配置的整周有效受控总分钟数是否少于旧配置。
     */
    public static boolean isWeeklyDurationReduced(ScheduleConfig oldConfig, ScheduleConfig newConfig) {
        return buildWeekBitSet(newConfig).cardinality() < buildWeekBitSet(oldConfig).cardinality();
    }

    /**
     * 自 {@code nowMillis} 起未来 24 小时内是否存在受控分钟被移除。
     */
    public static boolean isNearTermProtectionReduced(ScheduleConfig oldConfig,
                                                      ScheduleConfig newConfig,
                                                      long nowMillis) {
        BitSet oldBits = buildWeekBitSet(oldConfig);
        BitSet newBits = buildWeekBitSet(newConfig);
        return hasRemovedProtectionInWindow(
                oldBits, newBits, weekMinuteOf(nowMillis), LOOSENING_LOOKAHEAD_MINUTES);
    }

    private static boolean hasRemovedProtectionInWindow(BitSet oldBits,
                                                        BitSet newBits,
                                                        int startWeekMinute,
                                                        int durationMinutes) {
        int safeStart = ((startWeekMinute % MINUTES_PER_WEEK) + MINUTES_PER_WEEK) % MINUTES_PER_WEEK;
        int clampedDuration = Math.max(0, Math.min(MINUTES_PER_WEEK, durationMinutes));
        for (int offset = 0; offset < clampedDuration; offset++) {
            int minute = (safeStart + offset) % MINUTES_PER_WEEK;
            if (oldBits.get(minute) && !newBits.get(minute)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断新配置相对于旧配置是否构成「收紧」（存在至少一分钟由不受保护变为受保护）。
     */
    public static boolean isTighteningChange(ScheduleConfig oldConfig, ScheduleConfig newConfig) {
        BitSet oldBits = buildWeekBitSet(oldConfig);
        BitSet newBits = buildWeekBitSet(newConfig);
        newBits.andNot(oldBits);
        return !newBits.isEmpty();
    }

    /**
     * 将单条有效规则展开为整周 10080 分钟位图（周一 00:00 = 0，周日 23:59 = 10079）。
     * 忽略 {@link ScheduleRule#isEnabled()}，仅按起止时间与重复星期计算。
     */
    public static BitSet buildRuleWeekBitSet(ScheduleRule rule) {
        BitSet bits = new BitSet(MINUTES_PER_WEEK);
        if (rule == null || !rule.isValid()) {
            return bits;
        }
        int startMin = rule.getStartMinuteOfDay();
        int endMin = rule.getEndMinuteOfDay();
        for (int day = 0; day < 7; day++) {
            if (!rule.isDaySelected(day)) {
                continue;
            }
            if (endMin > startMin) {
                int from = day * ScheduleRule.MINUTES_PER_DAY + startMin;
                int to = day * ScheduleRule.MINUTES_PER_DAY + endMin;
                bits.set(from, to);
            } else {
                // 结束在次日（含起止相同表示连续 24 小时）：归属开始当天，覆盖 [start, 24:00) 和次日 [00:00, end)
                int dayStart = day * ScheduleRule.MINUTES_PER_DAY;
                bits.set(dayStart + startMin, dayStart + ScheduleRule.MINUTES_PER_DAY);
                int nextDay = (day + 1) % 7;
                int nextDayStart = nextDay * ScheduleRule.MINUTES_PER_DAY;
                if (endMin > 0) {
                    bits.set(nextDayStart, nextDayStart + endMin);
                }
            }
        }
        return bits;
    }

    /**
     * 判断两条规则在整周半开分钟区间上是否存在交集（首尾相接或不同星期不视为重叠）。
     */
    public static boolean doRulesOverlap(ScheduleRule first, ScheduleRule second) {
        if (first == null || second == null || !first.isValid() || !second.isValid()) {
            return false;
        }
        return buildRuleWeekBitSet(first).intersects(buildRuleWeekBitSet(second));
    }

    /**
     * 查找列表中除 {@code ignoreIndex} 外第一条与 {@code candidate} 重叠的已开启规则。
     */
    public static ScheduleRule findFirstOverlappingEnabledRule(List<ScheduleRule> rules,
                                                               ScheduleRule candidate,
                                                               int ignoreIndex) {
        if (rules == null || candidate == null) {
            return null;
        }
        for (int i = 0; i < rules.size(); i++) {
            if (i == ignoreIndex) {
                continue;
            }
            ScheduleRule existing = rules.get(i);
            if (existing != null && existing.isEnabled() && doRulesOverlap(candidate, existing)) {
                return existing;
            }
        }
        return null;
    }

    /**
     * 查找列表中除 {@code ignoreIndex} 外所有与 {@code candidate} 重叠的已开启规则。
     */
    public static List<ScheduleRule> findOverlappingEnabledRules(List<ScheduleRule> rules,
                                                                 ScheduleRule candidate,
                                                                 int ignoreIndex) {
        List<ScheduleRule> result = new ArrayList<>();
        if (rules == null || candidate == null) {
            return result;
        }
        for (int i = 0; i < rules.size(); i++) {
            if (i == ignoreIndex) {
                continue;
            }
            ScheduleRule existing = rules.get(i);
            if (existing != null && existing.isEnabled() && doRulesOverlap(candidate, existing)) {
                result.add(existing);
            }
        }
        return result;
    }

    /**
     * 保留 {@code keepEnabledIndex} 指向的规则开启，自动关闭列表中与之重叠的其他已开启规则。
     *
     * @return 自动关闭的规则数量
     */
    public static int disableOverlappingEnabledRules(List<ScheduleRule> rules, int keepEnabledIndex) {
        if (rules == null || keepEnabledIndex < 0 || keepEnabledIndex >= rules.size()) {
            return 0;
        }
        ScheduleRule target = rules.get(keepEnabledIndex);
        if (target == null || !target.isValid()) {
            return 0;
        }
        int disabledCount = 0;
        for (int i = 0; i < rules.size(); i++) {
            if (i == keepEnabledIndex) {
                continue;
            }
            ScheduleRule existing = rules.get(i);
            if (existing != null && existing.isEnabled() && doRulesOverlap(target, existing)) {
                existing.setEnabled(false);
                disabledCount++;
            }
        }
        return disabledCount;
    }

    /**
     * 查找列表中第一对互相重叠的已开启有效规则；无冲突时返回 {@code null}。
     */
    public static ScheduleRule[] findFirstOverlappingEnabledRulePair(List<ScheduleRule> rules) {
        if (rules == null || rules.size() < 2) {
            return null;
        }
        for (int i = 0; i < rules.size(); i++) {
            ScheduleRule first = rules.get(i);
            if (first == null || !first.isEnabled() || !first.isValid()) {
                continue;
            }
            for (int j = i + 1; j < rules.size(); j++) {
                ScheduleRule second = rules.get(j);
                if (second != null && second.isEnabled() && second.isValid()
                        && doRulesOverlap(first, second)) {
                    return new ScheduleRule[]{first, second};
                }
            }
        }
        return null;
    }

    /**
     * 根据现有已开启规则推导新建时段的默认星期掩码：优先勾选尚未被覆盖的星期。
     */
    public static int suggestDefaultDaysMask(List<ScheduleRule> existingRules) {
        int coveredMask = 0;
        if (existingRules != null) {
            for (ScheduleRule rule : existingRules) {
                if (rule != null && rule.isEnabled()) {
                    coveredMask |= (rule.getDaysOfWeekMask() & ScheduleRule.DAYS_ALL);
                }
            }
        }
        if (coveredMask == 0) {
            return ScheduleRule.DAYS_MON_TO_SAT;
        }
        int remaining = ScheduleRule.DAYS_ALL & ~coveredMask;
        return remaining != 0 ? remaining : ScheduleRule.DAYS_MON_TO_SAT;
    }

    /**
     * 将配置展开为整周 10080 分钟位图（周一 00:00 = 0，周日 23:59 = 10079）。
     */
    public static BitSet buildWeekBitSet(ScheduleConfig config) {
        BitSet bits = new BitSet(MINUTES_PER_WEEK);
        if (config == null || !config.hasEffectiveSchedule()) {
            bits.set(0, MINUTES_PER_WEEK);
            return bits;
        }
        for (ScheduleRule rule : config.getRules()) {
            if (rule == null || !rule.isEnabled() || !rule.isValid()) {
                continue;
            }
            bits.or(buildRuleWeekBitSet(rule));
        }
        return bits;
    }

    public static int weekMinuteOf(long timeMillis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(timeMillis);
        int dayIdx = ScheduleRule.dayIndexFromCalendar(cal.get(Calendar.DAY_OF_WEEK));
        int minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        return dayIdx * ScheduleRule.MINUTES_PER_DAY + minuteOfDay;
    }

    public String formatActiveStatusSummary(long nowMillis) {
        if (!isScheduleModeEnabled()) {
            return "全天生效中";
        }
        if (!isEffectiveScheduleModeEnabled()) {
            return "未开启时段 · 当前按全天管控生效";
        }
        boolean active = isAntiAddictionActiveAt(nowMillis);
        long nextBoundary = getNextBoundaryMillis(nowMillis);
        if (active) {
            if (nextBoundary <= 0) {
                return "管控中 · 覆盖整周";
            }
            return "管控中 · 至" + formatBoundaryTime(nowMillis, nextBoundary);
        }
        if (nextBoundary <= 0) {
            return "当前未管控 · 暂无有效时段";
        }
        return "当前未管控 · " + formatBoundaryTime(nowMillis, nextBoundary) + " 开始";
    }

    public String formatHomeInactiveBannerText(long nowMillis) {
        long nextBoundary = getNextBoundaryMillis(nowMillis);
        if (nextBoundary <= 0) {
            return "当前为非防沉迷时段";
        }
        return "当前为非防沉迷时段（下次生效：" + formatBoundaryTime(nowMillis, nextBoundary) + "）";
    }

    public static String formatDurationChinese(int totalMinutes) {
        int safe = Math.max(0, totalMinutes);
        int hours = safe / 60;
        int minutes = safe % 60;
        if (hours == 0) {
            return minutes + " 分钟";
        }
        if (minutes == 0) {
            return hours + " 小时";
        }
        return hours + " 小时 " + minutes + " 分钟";
    }

    /**
     * 按给定的 ID 顺序重排规则列表（消耗式匹配，防止重复 ID 导致重复条目）。
     * 未出现在 {@code orderedRuleIds} 中的规则会按原顺序追加到末尾，保证不丢失任何规则。
     */
    public static List<ScheduleRule> reorderRulesByIds(List<ScheduleRule> existingRules,
                                                       List<String> orderedRuleIds) {
        List<ScheduleRule> remaining = sanitizeRules(existingRules);
        if (orderedRuleIds == null || orderedRuleIds.isEmpty() || remaining.size() <= 1) {
            return remaining;
        }
        List<ScheduleRule> reordered = new ArrayList<>(remaining.size());
        for (String id : orderedRuleIds) {
            if (id == null) {
                continue;
            }
            for (int i = 0; i < remaining.size(); i++) {
                ScheduleRule candidate = remaining.get(i);
                if (id.equals(candidate.getId())) {
                    reordered.add(remaining.remove(i));
                    break;
                }
            }
        }
        reordered.addAll(remaining);
        return reordered;
    }

    /**
     * 仅按新顺序持久化 {@link #KEY_SCHEDULE_RULES_JSON}，不触碰模式开关与首次免门槛标记。
     *
     * @return 顺序实际发生变化并写入成功时返回 {@code true}
     */
    public boolean updateRulesOrder(List<ScheduleRule> orderedRules) {
        List<ScheduleRule> current = getRules();
        if (orderedRules == null || current.size() <= 1) {
            return false;
        }
        List<String> orderedIds = new ArrayList<>(orderedRules.size());
        for (ScheduleRule rule : orderedRules) {
            if (rule != null && rule.getId() != null) {
                orderedIds.add(rule.getId());
            }
        }
        List<ScheduleRule> reordered = reorderRulesByIds(current, orderedIds);
        if (reordered.equals(current)) {
            return false;
        }
        mmkv.putString(KEY_SCHEDULE_RULES_JSON, GSON.toJson(reordered));
        mmkv.commit();
        Log.d(TAG, "已更新时段顺序: rules=" + reordered.size());
        return true;
    }

    public static List<ScheduleRule> sanitizeRules(List<ScheduleRule> rawRules) {
        List<ScheduleRule> result = new ArrayList<>();
        if (rawRules == null) {
            return result;
        }
        for (ScheduleRule rule : rawRules) {
            if (rule == null) {
                continue;
            }
            result.add(new ScheduleRule(rule));
            if (result.size() >= MAX_RULES) {
                break;
            }
        }
        return result;
    }

    public static String toRulesJson(List<ScheduleRule> rules) {
        return GSON.toJson(sanitizeRules(rules));
    }

    public static List<ScheduleRule> parseRulesJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<ScheduleRule> parsed = GSON.fromJson(json, RULE_LIST_TYPE);
            return sanitizeRules(parsed);
        } catch (Exception e) {
            Log.w(TAG, "解析时段规则失败，回退空列表", e);
            return new ArrayList<>();
        }
    }

    private static String formatBoundaryTime(long nowMillis, long boundaryMillis) {
        Calendar nowCal = Calendar.getInstance();
        nowCal.setTimeInMillis(nowMillis);
        Calendar targetCal = Calendar.getInstance();
        targetCal.setTimeInMillis(boundaryMillis);

        int dayDiff = calculateDayDiff(nowCal, targetCal);
        String timeText = ScheduleRule.formatTime(
                targetCal.get(Calendar.HOUR_OF_DAY) * 60 + targetCal.get(Calendar.MINUTE));
        if (dayDiff == 0) {
            return "今日 " + timeText;
        }
        if (dayDiff == 1) {
            return "明日 " + timeText;
        }
        int dayIdx = ScheduleRule.dayIndexFromCalendar(targetCal.get(Calendar.DAY_OF_WEEK));
        return ScheduleRule.getDayLabel(dayIdx) + " " + timeText;
    }

    private static int calculateDayDiff(Calendar from, Calendar to) {
        Calendar a = (Calendar) from.clone();
        a.set(Calendar.HOUR_OF_DAY, 0);
        a.set(Calendar.MINUTE, 0);
        a.set(Calendar.SECOND, 0);
        a.set(Calendar.MILLISECOND, 0);

        Calendar b = (Calendar) to.clone();
        b.set(Calendar.HOUR_OF_DAY, 0);
        b.set(Calendar.MINUTE, 0);
        b.set(Calendar.SECOND, 0);
        b.set(Calendar.MILLISECOND, 0);

        long diffMs = b.getTimeInMillis() - a.getTimeInMillis();
        return (int) Math.round(diffMs / (24.0 * 60 * 60 * 1000));
    }
}
