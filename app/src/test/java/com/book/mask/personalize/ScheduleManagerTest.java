package com.book.mask.personalize;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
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

    @Test
    public void overlappingEnabledRules_addingAlreadyCoveredDayKeepsAllEnabledWithoutLoosening() {
        ScheduleRule oldR1 = new ScheduleRule("r1", 0, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAYS_WORKDAYS | ScheduleRule.DAY_SUNDAY, true);
        ScheduleRule oldR2 = new ScheduleRule("r2", 0, 11 * 60, ScheduleRule.DAY_SATURDAY, true);
        ScheduleRule oldR3 = new ScheduleRule("r3", 18 * 60, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_SATURDAY, true);
        ScheduleConfig oldConfig = new ScheduleConfig(true, Arrays.asList(oldR1, oldR2, oldR3));

        ScheduleRule newR1 = new ScheduleRule("r1", 0, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAYS_WORKDAYS | ScheduleRule.DAY_SUNDAY, true);
        ScheduleRule newR2 = new ScheduleRule("r2", 0, 11 * 60, ScheduleRule.DAY_SATURDAY, true);
        ScheduleRule newR3 = new ScheduleRule("r3", 18 * 60, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_SATURDAY | ScheduleRule.DAY_SUNDAY, true);
        ScheduleConfig newConfig = new ScheduleConfig(true, Arrays.asList(newR1, newR2, newR3));

        assertTrue(newR1.isEnabled());
        assertTrue(newR2.isEnabled());
        assertTrue(newR3.isEnabled());
        assertEquals(ScheduleManager.buildWeekBitSet(oldConfig),
                ScheduleManager.buildWeekBitSet(newConfig));
        assertEquals(9660, ScheduleManager.buildWeekBitSet(newConfig).cardinality());

        long saturdayEvening = timeOfWeek(5, 20, 0);
        long sundayNoon = timeOfWeek(6, 12, 28);
        assertFalse(ScheduleManager.isLooseningChange(oldConfig, newConfig, saturdayEvening));
        assertFalse(ScheduleManager.isLooseningChange(oldConfig, newConfig, sundayNoon));
        assertEquals(1440, ScheduleManager.computeTodayScheduledMinutes(newConfig, sundayNoon));
    }

    @Test
    public void overlappingEnabledRules_unionMergesDailyMinutesAndNextBoundary() {
        ScheduleRule morning = new ScheduleRule("r1", 8 * 60, 14 * 60,
                ScheduleRule.DAY_SATURDAY, true);
        ScheduleRule afternoon = new ScheduleRule("r2", 12 * 60, 18 * 60,
                ScheduleRule.DAY_SATURDAY, true);
        ScheduleConfig config = new ScheduleConfig(true, Arrays.asList(morning, afternoon));

        long saturdayMorning = timeOfWeek(5, 10, 0);
        long saturdayEnd = timeOfWeek(5, 18, 0);
        assertEquals(600, ScheduleManager.computeTodayScheduledMinutes(config, saturdayMorning));
        assertEquals(saturdayEnd, ScheduleManager.computeNextBoundaryMillis(config, saturdayMorning));
    }

    @Test
    public void overlappingEnabledRules_uncheckingRedundantRuleDoesNotLoosenWhileUniquePartStillLoosens() {
        ScheduleRule full = new ScheduleRule("r1", 0, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAYS_WORKDAYS | ScheduleRule.DAY_SUNDAY, true);
        ScheduleRule redundant = new ScheduleRule("r2", 18 * 60, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_SUNDAY, true);
        ScheduleRule redundantOff = new ScheduleRule("r2", 18 * 60, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_SUNDAY, false);
        long sundayEvening = timeOfWeek(6, 20, 0);
        assertFalse(ScheduleManager.isLooseningChange(
                new ScheduleConfig(true, Arrays.asList(full, redundant)),
                new ScheduleConfig(true, Arrays.asList(full, redundantOff)),
                sundayEvening));

        ScheduleRule withUnique = new ScheduleRule("r3", 18 * 60, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_SATURDAY | ScheduleRule.DAY_SUNDAY, true);
        ScheduleRule withUniqueOff = new ScheduleRule("r3", 18 * 60, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_SATURDAY | ScheduleRule.DAY_SUNDAY, false);
        assertTrue(ScheduleManager.isLooseningChange(
                new ScheduleConfig(true, Arrays.asList(full, withUnique)),
                new ScheduleConfig(true, Arrays.asList(full, withUniqueOff)),
                sundayEvening));
    }

    @Test
    public void twentyFourHourEndTime_formatsWithoutNextDayAndValidatesDuration() {
        ScheduleRule fullDay = new ScheduleRule("full", 0, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAYS_WORKDAYS, true);
        assertTrue(fullDay.isValid());
        assertFalse(fullDay.isCrossMidnight());
        assertEquals(1440, fullDay.getDurationMinutes());
        assertEquals("00:00 - 24:00", fullDay.formatTimeRange());

        ScheduleRule eveningToMidnight = new ScheduleRule("eve", 18 * 60, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_SUNDAY, true);
        assertTrue(eveningToMidnight.isValid());
        assertFalse(eveningToMidnight.isCrossMidnight());
        assertEquals(360, eveningToMidnight.getDurationMinutes());
        assertEquals("18:00 - 24:00", eveningToMidnight.formatTimeRange());

        ScheduleRule tooShort = new ScheduleRule("short", 23 * 60 + 50, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_MONDAY, true);
        assertFalse(tooShort.isValid());

        ScheduleRule exactMin = new ScheduleRule("min", 23 * 60 + 45, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_MONDAY, true);
        assertTrue(exactMin.isValid());
        assertEquals(15, exactMin.getDurationMinutes());
    }

    @Test
    public void legacyZeroEndMinute_normalizesTo1440WithIdenticalBitSet() {
        ScheduleRule fromConstructor = new ScheduleRule("c1", 0, 0, ScheduleRule.DAYS_MON_TO_SAT, true);
        assertEquals(ScheduleRule.MINUTES_PER_DAY, fromConstructor.getEndMinuteOfDay());
        assertFalse(fromConstructor.isCrossMidnight());
        assertEquals("00:00 - 24:00", fromConstructor.formatTimeRange());

        String legacyJson = "[{\"id\":\"legacy\",\"startMinuteOfDay\":1080,\"endMinuteOfDay\":0,"
                + "\"daysOfWeekMask\":" + ScheduleRule.DAY_SUNDAY + ",\"enabled\":true}]";
        List<ScheduleRule> parsed = ScheduleManager.parseRulesJson(legacyJson);
        assertEquals(1, parsed.size());
        ScheduleRule migrated = parsed.get(0);
        assertEquals(ScheduleRule.MINUTES_PER_DAY, migrated.getEndMinuteOfDay());
        assertEquals("18:00 - 24:00", migrated.formatTimeRange());

        ScheduleRule explicit = new ScheduleRule("explicit", 1080, ScheduleRule.MINUTES_PER_DAY,
                ScheduleRule.DAY_SUNDAY, true);
        assertEquals(
                ScheduleManager.buildRuleWeekBitSet(explicit),
                ScheduleManager.buildRuleWeekBitSet(migrated));

        long sundayNoon = timeOfWeek(6, 12, 0);
        ScheduleConfig oldConfig = new ScheduleConfig(true, Collections.singletonList(migrated));
        ScheduleConfig newConfig = new ScheduleConfig(true, Collections.singletonList(explicit));
        assertFalse(ScheduleManager.isLooseningChange(oldConfig, newConfig, sundayNoon));
        assertFalse(ScheduleManager.isTighteningChange(oldConfig, newConfig));
    }

    @Test
    public void crossMidnightRules_keepNextDayFormatting() {
        ScheduleRule overnight = new ScheduleRule("r1", 18 * 60, 9 * 60, ScheduleRule.DAYS_WORKDAYS, true);
        assertTrue(overnight.isCrossMidnight());
        assertEquals("18:00 - 次日 09:00", overnight.formatTimeRange());

        ScheduleRule pastMidnight = new ScheduleRule("r2", 23 * 60 + 30, 5, ScheduleRule.DAY_FRIDAY, true);
        assertTrue(pastMidnight.isCrossMidnight());
        assertEquals("23:30 - 次日 00:05", pastMidnight.formatTimeRange());

        ScheduleRule rolling24h = new ScheduleRule("r3", 9 * 60, 9 * 60, ScheduleRule.DAY_SATURDAY, true);
        assertTrue(rolling24h.isCrossMidnight());
        assertEquals(1440, rolling24h.getDurationMinutes());
        assertEquals("09:00 - 次日 09:00", rolling24h.formatTimeRange());
    }

    @Test
    public void formatDaysSummary_formatsWorkdaysWeekendRangesAndDiscreteDays() {
        assertDaysSummary("未选日期", 0);
        assertDaysSummary("每天", ScheduleRule.DAYS_ALL);
        assertDaysSummary("周一至周五", ScheduleRule.DAYS_WORKDAYS);
        assertDaysSummary("周末", ScheduleRule.DAYS_WEEKEND);
        assertDaysSummary("周一至周五、周日", ScheduleRule.DAYS_WORKDAYS | ScheduleRule.DAY_SUNDAY);
        assertDaysSummary("周一至周六", ScheduleRule.DAYS_MON_TO_SAT);
        assertDaysSummary("周二至周日", DAYS_TUE_TO_SUN);
        assertDaysSummary("周一至周四",
                ScheduleRule.DAY_MONDAY | ScheduleRule.DAY_TUESDAY
                        | ScheduleRule.DAY_WEDNESDAY | ScheduleRule.DAY_THURSDAY);
        assertDaysSummary("周五至周日",
                ScheduleRule.DAY_FRIDAY | ScheduleRule.DAY_SATURDAY | ScheduleRule.DAY_SUNDAY);
        assertDaysSummary("周一至周四、周六",
                ScheduleRule.DAY_MONDAY | ScheduleRule.DAY_TUESDAY
                        | ScheduleRule.DAY_WEDNESDAY | ScheduleRule.DAY_THURSDAY
                        | ScheduleRule.DAY_SATURDAY);
        assertDaysSummary("周一至周四、周末",
                ScheduleRule.DAY_MONDAY | ScheduleRule.DAY_TUESDAY
                        | ScheduleRule.DAY_WEDNESDAY | ScheduleRule.DAY_THURSDAY
                        | ScheduleRule.DAYS_WEEKEND);
        assertDaysSummary("周一至周三、周五至周日",
                ScheduleRule.DAY_MONDAY | ScheduleRule.DAY_TUESDAY | ScheduleRule.DAY_WEDNESDAY
                        | ScheduleRule.DAY_FRIDAY | ScheduleRule.DAY_SATURDAY
                        | ScheduleRule.DAY_SUNDAY);
        assertDaysSummary("周一、周末", ScheduleRule.DAY_MONDAY | ScheduleRule.DAYS_WEEKEND);
        assertDaysSummary("周一、周三、周五",
                ScheduleRule.DAY_MONDAY | ScheduleRule.DAY_WEDNESDAY | ScheduleRule.DAY_FRIDAY);
        assertDaysSummary("周一、周二", ScheduleRule.DAY_MONDAY | ScheduleRule.DAY_TUESDAY);
        assertDaysSummary("周日", ScheduleRule.DAY_SUNDAY);
    }

    @Test
    public void sanitizeRules_respectsMaxRulesLimitOf30() {
        assertEquals(30, ScheduleManager.MAX_RULES);

        List<ScheduleRule> raw = new ArrayList<>();
        for (int i = 0; i < 35; i++) {
            raw.add(new ScheduleRule("r" + i, 9 * 60, 18 * 60, ScheduleRule.DAYS_WORKDAYS, true));
        }

        List<ScheduleRule> sanitized = ScheduleManager.sanitizeRules(raw);
        assertEquals(30, sanitized.size());
        assertEquals("r0", sanitized.get(0).getId());
        assertEquals("r29", sanitized.get(29).getId());
    }

    private static void assertDaysSummary(String expected, int daysMask) {
        ScheduleRule rule = new ScheduleRule("test", 9 * 60, 18 * 60, daysMask, true);
        assertEquals(expected, rule.formatDaysSummary());
    }
}
