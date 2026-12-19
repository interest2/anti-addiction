package com.book.mask.personalize;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Calendar;
import java.util.Collections;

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
}
