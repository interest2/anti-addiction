package com.book.mask.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import com.book.mask.personalize.ScheduleRule;

import org.junit.Test;

public class ScheduleNavTest {

    @Test
    public void endMinuteLabelsForHour_restrictsHour24AndRemovesZeroAtHour0() {
        assertArrayEquals(new String[]{"00"}, ScheduleNav.endMinuteLabelsForHour(24));

        String[] hour0Labels = ScheduleNav.endMinuteLabelsForHour(0);
        assertEquals(11, hour0Labels.length);
        assertEquals("05", hour0Labels[0]);
        assertEquals("55", hour0Labels[10]);

        String[] regularLabels = ScheduleNav.endMinuteLabelsForHour(1);
        assertEquals(12, regularLabels.length);
        assertEquals("00", regularLabels[0]);
        assertEquals("55", regularLabels[11]);

        assertArrayEquals(regularLabels, ScheduleNav.endMinuteLabelsForHour(23));
    }

    @Test
    public void clampAndIndexConversions_preserveValuesAcrossHourModes() {
        // Hour 24 only allows 00 (index 0 -> minute 0 -> 1440)
        assertEquals(0, ScheduleNav.clampEndMinuteForHour(24, 35));
        assertEquals(0, ScheduleNav.endMinuteValueToIndex(24, 35));
        assertEquals(0, ScheduleNav.endMinuteIndexToValue(24, 0));
        assertEquals(ScheduleRule.MINUTES_PER_DAY, ScheduleNav.computeEndMinuteOfDay(24, 0));

        // Hour 0 forbids 00 and starts at 05 (index 0 -> 05, index 10 -> 55)
        assertEquals(5, ScheduleNav.clampEndMinuteForHour(0, 0));
        assertEquals(0, ScheduleNav.endMinuteValueToIndex(0, 0));
        assertEquals(30, ScheduleNav.clampEndMinuteForHour(0, 30));
        assertEquals(5, ScheduleNav.endMinuteValueToIndex(0, 30));
        assertEquals(5, ScheduleNav.endMinuteIndexToValue(0, 0));
        assertEquals(30, ScheduleNav.endMinuteIndexToValue(0, 5));
        assertEquals(55, ScheduleNav.endMinuteIndexToValue(0, 10));
        assertEquals(5, ScheduleNav.computeEndMinuteOfDay(0, 0));
        assertEquals(55, ScheduleNav.computeEndMinuteOfDay(0, 10));

        // Regular hours 1..23 map index directly * 5
        assertEquals(0, ScheduleNav.clampEndMinuteForHour(18, 0));
        assertEquals(0, ScheduleNav.endMinuteValueToIndex(18, 0));
        assertEquals(7, ScheduleNav.endMinuteValueToIndex(18, 35));
        assertEquals(0, ScheduleNav.endMinuteIndexToValue(18, 0));
        assertEquals(35, ScheduleNav.endMinuteIndexToValue(18, 7));
        assertEquals(23 * 60 + 55, ScheduleNav.computeEndMinuteOfDay(23, 11));
        assertEquals(1 * 60, ScheduleNav.computeEndMinuteOfDay(1, 0));
    }

    @Test
    public void splitEndMinuteOfDay_mapsLegacyZeroAnd1440To24_00() {
        assertArrayEquals(new int[]{24, 0}, ScheduleNav.splitEndMinuteOfDay(ScheduleRule.MINUTES_PER_DAY));
        assertArrayEquals(new int[]{24, 0}, ScheduleNav.splitEndMinuteOfDay(0));
        assertArrayEquals(new int[]{24, 0}, ScheduleNav.splitEndMinuteOfDay(23 * 60 + 58));
        assertArrayEquals(new int[]{0, 5}, ScheduleNav.splitEndMinuteOfDay(5));
        assertArrayEquals(new int[]{0, 30}, ScheduleNav.splitEndMinuteOfDay(30));
        assertArrayEquals(new int[]{1, 0}, ScheduleNav.splitEndMinuteOfDay(60));
        assertArrayEquals(new int[]{23, 55}, ScheduleNav.splitEndMinuteOfDay(23 * 60 + 55));
    }
}
