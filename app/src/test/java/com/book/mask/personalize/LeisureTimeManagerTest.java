package com.book.mask.personalize;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LeisureTimeManagerTest {

    @Test
    public void computeDailyQuota_coversAllFiveRanges() {
        LeisureTimeManager.DailyLeisureQuota allDay =
                LeisureTimeManager.computeDailyQuota(false, 0);
        assertFalse(allDay.scheduleModeEnabled);
        assertEquals(ScheduleRule.MINUTES_PER_DAY, allDay.todayScheduledMinutes);
        assertQuota(allDay, 3, 2, 1, 3);

        LeisureTimeManager.DailyLeisureQuota zeroMinutes =
                LeisureTimeManager.computeDailyQuota(true, 0);
        assertTrue(zeroMinutes.scheduleModeEnabled);
        assertQuota(zeroMinutes, 0, 0, 0, 0);

        LeisureTimeManager.DailyLeisureQuota shortMin =
                LeisureTimeManager.computeDailyQuota(true, 1);
        assertQuota(shortMin, 1, 1, 1, 3);

        LeisureTimeManager.DailyLeisureQuota shortMax =
                LeisureTimeManager.computeDailyQuota(true, 8 * 60);
        assertQuota(shortMax, 1, 1, 1, 3);

        LeisureTimeManager.DailyLeisureQuota mediumMin =
                LeisureTimeManager.computeDailyQuota(true, 8 * 60 + 1);
        assertQuota(mediumMin, 2, 2, 1, 3);

        LeisureTimeManager.DailyLeisureQuota mediumMax =
                LeisureTimeManager.computeDailyQuota(true, 16 * 60);
        assertQuota(mediumMax, 2, 2, 1, 3);

        LeisureTimeManager.DailyLeisureQuota longMin =
                LeisureTimeManager.computeDailyQuota(true, 16 * 60 + 1);
        assertQuota(longMin, 3, 2, 1, 3);
    }

    @Test
    public void sharedPool_oneToEightHours_allowsEitherTierOnce() {
        LeisureTimeManager.DailyLeisureQuota quota =
                LeisureTimeManager.computeDailyQuota(true, 6 * 60);

        // 初始共享 1 次，3 个槽位均可选，总剩余必须为 1
        assertRemaining(quota, 0, 0, false, 0, 1, 1, 1);
        assertSlotAvailability(quota, false, false, 0, false, 0, true, true, true);
        // 消费大档 1 或大档 2 或小档任一槽位后，总池归零，3 槽位均不可用
        assertSlotAvailability(quota, true, false, 0, false, 0, false, false, false);
        assertSlotAvailability(quota, false, true, 0, false, 0, false, false, false);
        assertSlotAvailability(quota, false, false, 1, false, 0, false, false, false);
    }

    @Test
    public void sharedPool_eightToSixteenHours_respectsPoolAndSlotCaps() {
        LeisureTimeManager.DailyLeisureQuota quota =
                LeisureTimeManager.computeDailyQuota(true, 12 * 60);

        assertRemaining(quota, 0, 0, false, 0, 2, 1, 2);
        assertSlotAvailability(quota, false, false, 0, false, 0, true, true, true);
        // 先用掉大档 2 -> 大档 1 与小档仍可用
        assertSlotAvailability(quota, false, true, 0, false, 0, true, false, true);
        // 用掉大档 1 + 大档 2 -> 总池归零
        assertSlotAvailability(quota, true, true, 0, false, 0, false, false, false);
        // 用掉小档 -> 小档不可用，两个大档任选其一
        assertSlotAvailability(quota, false, false, 1, false, 0, true, true, false);
        // 用掉大档 1 + 小档 -> 总池归零
        assertSlotAvailability(quota, true, false, 1, false, 0, false, false, false);
    }

    @Test
    public void sharedPool_allDayAndLongSchedule_trackEachSlotIndependently() {
        LeisureTimeManager.DailyLeisureQuota allDay =
                LeisureTimeManager.computeDailyQuota(false, 0);
        LeisureTimeManager.DailyLeisureQuota longSchedule =
                LeisureTimeManager.computeDailyQuota(true, 18 * 60);

        for (LeisureTimeManager.DailyLeisureQuota quota :
                new LeisureTimeManager.DailyLeisureQuota[] { allDay, longSchedule }) {
            assertRemaining(quota, 0, 0, false, 0, 2, 1, 3);
            assertSlotAvailability(quota, false, false, 0, false, 0, true, true, true);
            assertSlotAvailability(quota, true, false, 0, false, 0, false, true, true);
            assertSlotAvailability(quota, false, true, 0, false, 0, true, false, true);
            assertSlotAvailability(quota, true, true, 0, false, 0, false, false, true);
            assertSlotAvailability(quota, false, false, 1, false, 0, true, true, false);
            assertSlotAvailability(quota, true, false, 1, false, 0, false, true, false);
            assertSlotAvailability(quota, true, true, 1, false, 0, false, false, false);
        }
    }

    @Test
    public void eveningCap_convergesCorrectlyWithSharedPool() {
        LeisureTimeManager.DailyLeisureQuota shortQuota =
                LeisureTimeManager.computeDailyQuota(true, 4 * 60);
        // 1~8h 日间已用大档 1 -> 总池耗尽，晚间不可再用
        assertRemaining(shortQuota, 1, 0, true, 0, 0, 0, 0);
        assertSlotAvailability(shortQuota, true, false, 0, true, 0, false, false, false);
        // 1~8h 日间未用 -> 晚间总余次收敛为 1，但三大/小档均可自由选择
        assertRemaining(shortQuota, 0, 0, true, 0, 1, 1, 1);
        assertSlotAvailability(shortQuota, false, false, 0, true, 0, true, true, true);
        // 晚间消费 1 次任意档（此处以小档为例）后总余次与各档可用性全部归零
        assertRemaining(shortQuota, 0, 1, true, 1, 0, 0, 0);
        assertSlotAvailability(shortQuota, false, false, 1, true, 1, false, false, false);

        LeisureTimeManager.DailyLeisureQuota mediumQuota =
                LeisureTimeManager.computeDailyQuota(true, 10 * 60);
        // 8~16h 日间已用小档 -> 仍剩 1 次大档余额，晚间小档不可用、两大档均自由可选
        assertRemaining(mediumQuota, 0, 1, true, 0, 1, 0, 1);
        assertSlotAvailability(mediumQuota, false, false, 1, true, 0, true, true, false);
        // 晚间消费 1 次大档后归零
        assertRemaining(mediumQuota, 1, 1, true, 1, 0, 0, 0);
        assertSlotAvailability(mediumQuota, true, false, 1, true, 1, false, false, false);

        LeisureTimeManager.DailyLeisureQuota allDay =
                LeisureTimeManager.computeDailyQuota(false, 0);
        // 全天管控日间未用 -> 晚间总余次收敛为 1，但 3 槽位仍均可自由选
        assertRemaining(allDay, 0, 0, true, 0, 1, 1, 1);
        assertSlotAvailability(allDay, false, false, 0, true, 0, true, true, true);
        // 晚间消费 1 次大档 1 后归零
        assertRemaining(allDay, 1, 0, true, 1, 0, 0, 0);
        assertSlotAvailability(allDay, true, false, 0, true, 1, false, false, false);
    }

    @Test
    public void midDaySwitch_fromAllDayUsedToShortSchedule_clampsToZero() {
        LeisureTimeManager.DailyLeisureQuota shortQuota =
                LeisureTimeManager.computeDailyQuota(true, 3 * 60);
        assertRemaining(shortQuota, 2, 0, false, 0, 0, 0, 0);
        assertSlotAvailability(shortQuota, true, true, 0, false, 0, false, false, false);
    }

    @Test
    public void slotStatusHints_distinguishUsedAndPoolEmpty() {
        LeisureTimeManager.DailyLeisureQuota zeroQuota =
                LeisureTimeManager.computeDailyQuota(true, 0);
        assertSlotHints(zeroQuota, false, false, 0, false, 0, "", "", "");

        LeisureTimeManager.DailyLeisureQuota shortQuota =
                LeisureTimeManager.computeDailyQuota(true, 6 * 60);
        assertSlotHints(shortQuota, false, false, 0, false, 0, "", "", "");
        assertSlotHints(shortQuota, true, false, 0, false, 0, "", "", "");
        assertSlotHints(shortQuota, false, false, 0, true, 0, "", "", "");

        LeisureTimeManager.DailyLeisureQuota allDay =
                LeisureTimeManager.computeDailyQuota(false, 0);
        assertSlotHints(allDay, false, false, 0, false, 0, "", "", "");
        assertSlotHints(allDay, true, false, 0, false, 0, "已用", "", "");
        assertSlotHints(allDay, false, true, 0, false, 0, "", "已用", "");
        assertSlotHints(allDay, false, false, 1, false, 0, "", "", "已用");
        assertSlotHints(allDay, true, false, 0, true, 0, "已用", "", "");
        assertSlotHints(allDay, true, true, 1, false, 0, "", "", "");
    }

    @Test
    public void resolveEffectiveRelaxedSlot_preservesPreferredOrFallsBackInOrder() {
        LeisureTimeManager.DailyLeisureQuota allDay =
                LeisureTimeManager.computeDailyQuota(false, 0);
        assertEquals(
                LeisureTimeManager.RelaxedSlot.LARGE_2,
                LeisureTimeManager.resolveEffectiveRelaxedSlot(
                        allDay, LeisureTimeManager.RelaxedSlot.LARGE_2, false, false, 0, false, 0));
        // 大档 1 已用，首选大档 1 回退到大档 2
        assertEquals(
                LeisureTimeManager.RelaxedSlot.LARGE_2,
                LeisureTimeManager.resolveEffectiveRelaxedSlot(
                        allDay, LeisureTimeManager.RelaxedSlot.LARGE_1, true, false, 0, false, 0));
        // 两大档均已用，回退到小档
        assertEquals(
                LeisureTimeManager.RelaxedSlot.SHORT,
                LeisureTimeManager.resolveEffectiveRelaxedSlot(
                        allDay, LeisureTimeManager.RelaxedSlot.LARGE_1, true, true, 0, false, 0));
        // 小档已用，首选小档回退到大档 1
        assertEquals(
                LeisureTimeManager.RelaxedSlot.LARGE_1,
                LeisureTimeManager.resolveEffectiveRelaxedSlot(
                        allDay, LeisureTimeManager.RelaxedSlot.SHORT, false, false, 1, false, 0));
        // 晚间窗口不再禁用大档，首选未用的大档 2 仍保持不变
        assertEquals(
                LeisureTimeManager.RelaxedSlot.LARGE_2,
                LeisureTimeManager.resolveEffectiveRelaxedSlot(
                        allDay, LeisureTimeManager.RelaxedSlot.LARGE_2, false, false, 0, true, 0));
    }

    @Test
    public void formatRelaxedSlotSummary_matchesBothModes() {
        assertEquals(
                "30分钟 · 连续计时",
                LeisureTimeManager.formatRelaxedSlotSummary(
                        30, LeisureTimeManager.RelaxedDurationMode.VALIDITY, 60));
        assertEquals(
                "40分钟 · 弹性80分钟",
                LeisureTimeManager.formatRelaxedSlotSummary(
                        40, LeisureTimeManager.RelaxedDurationMode.WINDOW_ACCUMULATED, 80));
    }

    @Test
    public void relaxedSlotLimits_preserveTwoLarge40AndOneShort20Caps() {
        assertEquals(15, LeisureTimeManager.RelaxedSlot.LARGE_1.getMinMinutes());
        assertEquals(40, LeisureTimeManager.RelaxedSlot.LARGE_1.getMaxMinutes());
        assertEquals(15, LeisureTimeManager.RelaxedSlot.LARGE_2.getMinMinutes());
        assertEquals(40, LeisureTimeManager.RelaxedSlot.LARGE_2.getMaxMinutes());
        assertEquals(10, LeisureTimeManager.RelaxedSlot.SHORT.getMinMinutes());
        assertEquals(20, LeisureTimeManager.RelaxedSlot.SHORT.getMaxMinutes());
        assertEquals(
                LeisureTimeManager.RelaxedDurationMode.VALIDITY,
                LeisureTimeManager.RelaxedSlot.LARGE_1.getDefaultDurationMode());
        assertEquals(60, LeisureTimeManager.RelaxedSlot.LARGE_1.getDefaultWindowMinutes());
        assertEquals(
                LeisureTimeManager.RelaxedDurationMode.WINDOW_ACCUMULATED,
                LeisureTimeManager.RelaxedSlot.LARGE_2.getDefaultDurationMode());
        assertEquals(60, LeisureTimeManager.RelaxedSlot.LARGE_2.getDefaultWindowMinutes());
        assertEquals(
                LeisureTimeManager.RelaxedDurationMode.VALIDITY,
                LeisureTimeManager.RelaxedSlot.SHORT.getDefaultDurationMode());
        assertEquals(40, LeisureTimeManager.RelaxedSlot.SHORT.getDefaultWindowMinutes());
    }

    private static void assertSlotAvailability(
            LeisureTimeManager.DailyLeisureQuota quota,
            boolean large1Used,
            boolean large2Used,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmShortUsed,
            boolean expectedLarge1,
            boolean expectedLarge2,
            boolean expectedShort) {
        assertEquals(
                expectedLarge1,
                LeisureTimeManager.isRelaxedSlotAvailable(
                        quota,
                        LeisureTimeManager.RelaxedSlot.LARGE_1,
                        large1Used,
                        large2Used,
                        shortUsed,
                        inEveningCap,
                        postEightPmShortUsed));
        assertEquals(
                expectedLarge2,
                LeisureTimeManager.isRelaxedSlotAvailable(
                        quota,
                        LeisureTimeManager.RelaxedSlot.LARGE_2,
                        large1Used,
                        large2Used,
                        shortUsed,
                        inEveningCap,
                        postEightPmShortUsed));
        assertEquals(
                expectedShort,
                LeisureTimeManager.isRelaxedSlotAvailable(
                        quota,
                        LeisureTimeManager.RelaxedSlot.SHORT,
                        large1Used,
                        large2Used,
                        shortUsed,
                        inEveningCap,
                        postEightPmShortUsed));
    }

    private static void assertSlotHints(
            LeisureTimeManager.DailyLeisureQuota quota,
            boolean large1Used,
            boolean large2Used,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmShortUsed,
            String expectedLarge1Hint,
            String expectedLarge2Hint,
            String expectedShortHint) {
        assertEquals(
                expectedLarge1Hint,
                LeisureTimeManager.resolveRelaxedSlotStatusHint(
                        quota,
                        LeisureTimeManager.RelaxedSlot.LARGE_1,
                        large1Used,
                        large2Used,
                        shortUsed,
                        inEveningCap,
                        postEightPmShortUsed));
        assertEquals(
                expectedLarge2Hint,
                LeisureTimeManager.resolveRelaxedSlotStatusHint(
                        quota,
                        LeisureTimeManager.RelaxedSlot.LARGE_2,
                        large1Used,
                        large2Used,
                        shortUsed,
                        inEveningCap,
                        postEightPmShortUsed));
        assertEquals(
                expectedShortHint,
                LeisureTimeManager.resolveRelaxedSlotStatusHint(
                        quota,
                        LeisureTimeManager.RelaxedSlot.SHORT,
                        large1Used,
                        large2Used,
                        shortUsed,
                        inEveningCap,
                        postEightPmShortUsed));
    }

    private static void assertQuota(
            LeisureTimeManager.DailyLeisureQuota quota,
            int expectedTotal,
            int expectedLarge,
            int expectedShort,
            int expectedStrict) {
        assertEquals(expectedTotal, quota.getRelaxedTotalLimit());
        assertEquals(expectedTotal, quota.relaxedTotalLimit);
        assertEquals(expectedLarge, quota.relaxedLargeLimit);
        assertEquals(expectedShort, quota.relaxedShortLimit);
        assertEquals(expectedStrict, quota.strictLimit);
    }

    private static void assertRemaining(
            LeisureTimeManager.DailyLeisureQuota quota,
            int largeUsed,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmShortUsed,
            int expectedLarge,
            int expectedShort,
            int expectedTotal) {
        assertEquals(
                expectedLarge,
                LeisureTimeManager.computeLargeRemaining(
                        quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed));
        assertEquals(
                expectedShort,
                LeisureTimeManager.computeShortRemaining(
                        quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed));
        assertEquals(
                expectedTotal,
                LeisureTimeManager.computeTotalRelaxedRemaining(
                        quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed));
    }
}
