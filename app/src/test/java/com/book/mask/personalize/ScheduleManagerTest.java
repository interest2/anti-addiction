package com.book.mask.personalize;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

public class ScheduleManagerTest {

    private static final int DAYS_TUE_TO_SUN = ScheduleRule.DAYS_ALL ^ ScheduleRule.DAY_MONDAY;
    private static final int DAYS_TUE_TO_SAT = ScheduleRule.DAYS_MON_TO_SAT ^ ScheduleRule.DAY_MONDAY;

    private static long timeOfWeek(int dayOffsetFromMonday, int hour, int minute) {
        Calendar cal = Calendar.getInstance();
        cal.set(2026, Calendar.DECEMBER, 14, 0, 0, 0);
        cal.set(Calendar.MILLISECOND, 0);
        assertEquals(Calendar.MONDAY, cal.get(Calendar.DAY_OF_WEEK));
        cal.add(Calendar.DAY_OF_MONTH, dayOffsetFromMonday);
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        return cal.getTimeInMillis();
    }

    private static ScheduleConfig singleRuleConfig(int startHour, int endHour, int daysMask, boolean enabled) {
        ScheduleRule rule = new ScheduleRule("r1", startHour * 60, endHour * 60, daysMask, enabled);
        return new ScheduleConfig(true, Collections.singletonList(rule));
    }

    @Test
    public void shiftDaysOutsideLookaheadWithSameWeeklyDuration_doesNotLoosen() {
        ScheduleConfig oldConfig = singleRuleConfig(18, 9, ScheduleRule.DAYS_MON_TO_SAT, true);
        ScheduleConfig newConfig = singleRuleConfig(18, 9, DAYS_TUE_TO_SUN, true);
        long saturdayNight = timeOfWeek(5, 21, 0);

        assertFalse(ScheduleManager.isWeeklyDurationReduced(oldConfig, newConfig));
        assertFalse(ScheduleManager.isNearTermProtectionReduced(oldConfig, newConfig, saturdayNight));
        assertFalse(ScheduleManager.isLooseningChange(oldConfig, newConfig, saturdayNight));
    }

    @Test
    public void shiftDaysOutsideLookaheadWithLongerWeeklyDuration_doesNotLoosen() {
        ScheduleConfig oldConfig = singleRuleConfig(9, 18, ScheduleRule.DAYS_WORKDAYS, true);
        ScheduleConfig newConfig = singleRuleConfig(9, 18, DAYS_TUE_TO_SUN, true);
        long fridayAfternoon = timeOfWeek(4, 15, 0);

        assertFalse(ScheduleManager.isWeeklyDurationReduced(oldConfig, newConfig));
        assertFalse(ScheduleManager.isNearTermProtectionReduced(oldConfig, newConfig, fridayAfternoon));
        assertFalse(ScheduleManager.isLooseningChange(oldConfig, newConfig, fridayAfternoon));
    }

    @Test
    public void shiftDaysWithSameWeeklyDurationButRemovingActiveNow_loosens() {
        ScheduleConfig oldConfig = singleRuleConfig(18, 9, ScheduleRule.DAYS_MON_TO_SAT, true);
        ScheduleConfig newConfig = singleRuleConfig(18, 9, DAYS_TUE_TO_SUN, true);
        long mondayEvening = timeOfWeek(0, 20, 0);

        assertFalse(ScheduleManager.isWeeklyDurationReduced(oldConfig, newConfig));
        assertTrue(ScheduleManager.isNearTermProtectionReduced(oldConfig, newConfig, mondayEvening));
        assertTrue(ScheduleManager.isLooseningChange(oldConfig, newConfig, mondayEvening));
    }

    @Test
    public void removeProtectionAcrossWeekBoundaryWithinLookahead_loosens() {
        ScheduleConfig oldConfig = singleRuleConfig(9, 18, ScheduleRule.DAYS_MON_TO_SAT, true);
        ScheduleConfig newConfig = singleRuleConfig(9, 18, DAYS_TUE_TO_SUN, true);
        long sundayLateNight = timeOfWeek(6, 23, 0);

        assertFalse(ScheduleManager.isWeeklyDurationReduced(oldConfig, newConfig));
        assertTrue(ScheduleManager.isNearTermProtectionReduced(oldConfig, newConfig, sundayLateNight));
        assertTrue(ScheduleManager.isLooseningChange(oldConfig, newConfig, sundayLateNight));
    }

    @Test
    public void reduceWeeklyDurationWithoutNearTermRemoval_loosens() {
        ScheduleConfig oldConfig = singleRuleConfig(18, 9, ScheduleRule.DAYS_MON_TO_SAT, true);
        ScheduleConfig newConfig = singleRuleConfig(18, 9, DAYS_TUE_TO_SAT, true);
        long wednesdayNoon = timeOfWeek(2, 12, 0);

        assertFalse(ScheduleManager.isNearTermProtectionReduced(oldConfig, newConfig, wednesdayNoon));
        assertTrue(ScheduleManager.isWeeklyDurationReduced(oldConfig, newConfig));
        assertTrue(ScheduleManager.isLooseningChange(oldConfig, newConfig, wednesdayNoon));
    }

    @Test
    public void allDayAndCustomModeTransitions_behaveAsExpected() {
        ScheduleConfig allDay = new ScheduleConfig(false, Collections.emptyList());
        ScheduleConfig custom = singleRuleConfig(18, 9, ScheduleRule.DAYS_MON_TO_SAT, true);
        ScheduleConfig allRulesDisabled = singleRuleConfig(18, 9, ScheduleRule.DAYS_MON_TO_SAT, false);
        long wednesdayNoon = timeOfWeek(2, 12, 0);

        assertTrue(ScheduleManager.isLooseningChange(allDay, custom, wednesdayNoon));
        assertFalse(ScheduleManager.isLooseningChange(custom, allDay, wednesdayNoon));
        assertFalse(ScheduleManager.isLooseningChange(custom, allRulesDisabled, wednesdayNoon));
    }

    @Test
    public void doRulesOverlap_detectsCrossMidnightAndWeekdayOverlaps() {
        // 图 1 场景：周二至周日 18:00-09:00 与 周一至周六 17:00-08:00
        ScheduleRule tueToSunEvening = new ScheduleRule("r1", 18 * 60, 9 * 60, DAYS_TUE_TO_SUN, true);
        ScheduleRule monToSatEvening = new ScheduleRule("r2", 17 * 60, 8 * 60, ScheduleRule.DAYS_MON_TO_SAT, true);
        assertTrue(ScheduleManager.doRulesOverlap(tueToSunEvening, monToSatEvening));

        // 工作日夜间 vs 周末夜间（无交集）
        ScheduleRule workdayNight = new ScheduleRule("r3", 22 * 60, 8 * 60, ScheduleRule.DAYS_WORKDAYS, true);
        ScheduleRule weekendNight = new ScheduleRule("r4", 23 * 60, 9 * 60, ScheduleRule.DAYS_WEEKEND, true);
        assertFalse(ScheduleManager.doRulesOverlap(workdayNight, weekendNight));

        // 周五跨零点至周六 08:00 vs 周六 08:00-12:00（半开区间边界相接不重叠）
        ScheduleRule fridayNight = new ScheduleRule("r5", 22 * 60, 8 * 60, ScheduleRule.DAY_FRIDAY, true);
        ScheduleRule saturdayMorningAdjacent = new ScheduleRule("r6", 8 * 60, 12 * 60, ScheduleRule.DAY_SATURDAY, true);
        ScheduleRule saturdayMorningOverlap = new ScheduleRule("r7", 7 * 60 + 30, 12 * 60, ScheduleRule.DAY_SATURDAY, true);
        assertFalse(ScheduleManager.doRulesOverlap(fridayNight, saturdayMorningAdjacent));
        assertTrue(ScheduleManager.doRulesOverlap(fridayNight, saturdayMorningOverlap));

        // 同日首尾相接不重叠
        ScheduleRule morning = new ScheduleRule("r8", 8 * 60, 12 * 60, ScheduleRule.DAYS_WORKDAYS, true);
        ScheduleRule afternoon = new ScheduleRule("r9", 12 * 60, 18 * 60, ScheduleRule.DAYS_WORKDAYS, true);
        assertFalse(ScheduleManager.doRulesOverlap(morning, afternoon));
    }

    @Test
    public void findOverlappingEnabledRules_respectsEnabledState() {
        ScheduleRule enabledEvening = new ScheduleRule("r1", 18 * 60, 9 * 60, DAYS_TUE_TO_SUN, true);
        ScheduleRule disabledOverlap = new ScheduleRule("r2", 17 * 60, 8 * 60, ScheduleRule.DAYS_MON_TO_SAT, false);
        ScheduleRule enabledMidday = new ScheduleRule("r3", 12 * 60, 14 * 60, ScheduleRule.DAYS_ALL, true);
        List<ScheduleRule> rules = Arrays.asList(enabledEvening, disabledOverlap, enabledMidday);

        // 已关闭的规则不阻塞查找（仅与 disabledOverlap 重叠的周一 17:00-18:00 返回 null），忽略自身也不阻塞
        ScheduleRule overlapsOnlyDisabled = new ScheduleRule("r0", 17 * 60, 18 * 60, ScheduleRule.DAY_MONDAY, true);
        assertNull(ScheduleManager.findFirstOverlappingEnabledRule(rules, overlapsOnlyDisabled, -1));
        assertNull(ScheduleManager.findFirstOverlappingEnabledRule(rules, enabledEvening, 0));

        // 与已开启规则重叠的候选会被找到
        ScheduleRule candidate = new ScheduleRule("r4", 19 * 60, 21 * 60, ScheduleRule.DAY_WEDNESDAY, true);
        ScheduleRule conflict = ScheduleManager.findFirstOverlappingEnabledRule(rules, candidate, -1);
        assertNotNull(conflict);
        assertEquals("r1", conflict.getId());

        // 重叠规则处于关闭状态时，不存在互相重叠的已开启规则对
        assertNull(ScheduleManager.findFirstOverlappingEnabledRulePair(rules));

        // 重叠规则也开启后，应检测到 r1 与 r2 冲突
        disabledOverlap.setEnabled(true);
        ScheduleRule[] conflictPair = ScheduleManager.findFirstOverlappingEnabledRulePair(rules);
        assertNotNull(conflictPair);
        assertEquals("r1", conflictPair[0].getId());
        assertEquals("r2", conflictPair[1].getId());
    }

    @Test
    public void suggestDefaultDaysMask_prefersUncoveredWeekdays() {
        assertEquals(ScheduleRule.DAYS_MON_TO_SAT,
                ScheduleManager.suggestDefaultDaysMask(Collections.emptyList()));

        ScheduleRule disabledAll = new ScheduleRule("r0", 18 * 60, 9 * 60, ScheduleRule.DAYS_ALL, false);
        assertEquals(ScheduleRule.DAYS_MON_TO_SAT,
                ScheduleManager.suggestDefaultDaysMask(Collections.singletonList(disabledAll)));

        ScheduleRule workdays = new ScheduleRule("r1", 22 * 60, 8 * 60, ScheduleRule.DAYS_WORKDAYS, true);
        assertEquals(ScheduleRule.DAYS_WEEKEND,
                ScheduleManager.suggestDefaultDaysMask(Collections.singletonList(workdays)));

        ScheduleRule tueToSun = new ScheduleRule("r2", 18 * 60, 9 * 60, DAYS_TUE_TO_SUN, true);
        assertEquals(ScheduleRule.DAY_MONDAY,
                ScheduleManager.suggestDefaultDaysMask(Collections.singletonList(tueToSun)));

        ScheduleRule allDays = new ScheduleRule("r3", 12 * 60, 14 * 60, ScheduleRule.DAYS_ALL, true);
        assertEquals(ScheduleRule.DAYS_MON_TO_SAT,
                ScheduleManager.suggestDefaultDaysMask(Collections.singletonList(allDays)));
    }

    @Test
    public void reorderRulesByIds_reordersMatchesAndPreservesUnlistedRules() {
        ScheduleRule r1 = new ScheduleRule("r1", 18 * 60, 9 * 60, ScheduleRule.DAYS_WORKDAYS, true);
        ScheduleRule r2 = new ScheduleRule("r2", 22 * 60, 8 * 60, ScheduleRule.DAYS_WEEKEND, true);
        ScheduleRule r3 = new ScheduleRule("r3", 12 * 60, 14 * 60, ScheduleRule.DAYS_ALL, false);
        List<ScheduleRule> existing = Arrays.asList(r1, r2, r3);

        List<ScheduleRule> fullReorder = ScheduleManager.reorderRulesByIds(
                existing, Arrays.asList("r3", "r1", "r2"));
        assertEquals(3, fullReorder.size());
        assertEquals("r3", fullReorder.get(0).getId());
        assertEquals("r1", fullReorder.get(1).getId());
        assertEquals("r2", fullReorder.get(2).getId());

        List<ScheduleRule> partialWithUnknownAndDuplicates = ScheduleManager.reorderRulesByIds(
                existing, Arrays.asList("unknown", "r2", "r2", null));
        assertEquals(3, partialWithUnknownAndDuplicates.size());
        assertEquals("r2", partialWithUnknownAndDuplicates.get(0).getId());
        assertEquals("r1", partialWithUnknownAndDuplicates.get(1).getId());
        assertEquals("r3", partialWithUnknownAndDuplicates.get(2).getId());

        long wednesdayNoon = timeOfWeek(2, 12, 0);
        ScheduleConfig oldConfig = new ScheduleConfig(true, existing);
        ScheduleConfig newConfig = new ScheduleConfig(true, fullReorder);
        assertFalse(ScheduleManager.isLooseningChange(oldConfig, newConfig, wednesdayNoon));
    }
}
