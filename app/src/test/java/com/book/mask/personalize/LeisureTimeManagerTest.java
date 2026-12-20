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

        // 初始共享 1 次，两档均可点选，总剩余必须为 1
        assertRemaining(quota, 0, 0, false, 0, 1, 1, 1);
        // 消费 1 次大档后，总池归零，两档均不可用
        assertRemaining(quota, 1, 0, false, 0, 0, 0, 0);
        // 消费 1 次小档后，总池归零，两档均不可用
        assertRemaining(quota, 0, 1, false, 0, 0, 0, 0);
    }

    @Test
    public void sharedPool_eightToSixteenHours_respectsPoolAndTierCaps() {
        LeisureTimeManager.DailyLeisureQuota quota =
                LeisureTimeManager.computeDailyQuota(true, 12 * 60);

        // 初始共 2 次：大档余 2 次，小档受单档上限约束余 1 次
        assertRemaining(quota, 0, 0, false, 0, 2, 1, 2);
        // 用掉 1 次大档 -> 还剩 1 次，大档/小档各可任选 1 次
        assertRemaining(quota, 1, 0, false, 0, 1, 1, 1);
        // 用掉 2 次大档 -> 总池归零
        assertRemaining(quota, 2, 0, false, 0, 0, 0, 0);
        // 用掉 1 次小档 -> 小档已达单档上限余 0，大档还剩 1 次
        assertRemaining(quota, 0, 1, false, 0, 1, 0, 1);
        // 用掉 1 大 + 1 小 -> 总池归零
        assertRemaining(quota, 1, 1, false, 0, 0, 0, 0);
    }

    @Test
    public void sharedPool_allDayAndLongSchedule_keepTwoLargeOneShort() {
        LeisureTimeManager.DailyLeisureQuota allDay =
                LeisureTimeManager.computeDailyQuota(false, 0);
        LeisureTimeManager.DailyLeisureQuota longSchedule =
                LeisureTimeManager.computeDailyQuota(true, 18 * 60);

        for (LeisureTimeManager.DailyLeisureQuota quota :
                new LeisureTimeManager.DailyLeisureQuota[] { allDay, longSchedule }) {
            assertRemaining(quota, 0, 0, false, 0, 2, 1, 3);
            assertRemaining(quota, 1, 0, false, 0, 1, 1, 2);
            assertRemaining(quota, 2, 0, false, 0, 0, 1, 1);
            assertRemaining(quota, 0, 1, false, 0, 2, 0, 2);
            assertRemaining(quota, 1, 1, false, 0, 1, 0, 1);
            assertRemaining(quota, 2, 1, false, 0, 0, 0, 0);
        }
    }

    @Test
    public void eveningCap_convergesCorrectlyWithSharedPool() {
        LeisureTimeManager.DailyLeisureQuota shortQuota =
                LeisureTimeManager.computeDailyQuota(true, 4 * 60);
        // 1~8h 日间已用 1 次大档 -> 总池耗尽，晚间不可再保留小档
        assertRemaining(shortQuota, 1, 0, true, 0, 0, 0, 0);
        // 1~8h 日间未用 -> 晚间大档禁用，最多保留 1 次小档
        assertRemaining(shortQuota, 0, 0, true, 0, 0, 1, 1);
        // 晚间消费 1 次小档后归零
        assertRemaining(shortQuota, 0, 1, true, 1, 0, 0, 0);

        LeisureTimeManager.DailyLeisureQuota mediumQuota =
                LeisureTimeManager.computeDailyQuota(true, 10 * 60);
        // 8~16h 日间已用 1 次小档 -> 仍剩 1 次大档余额，晚间折算为 1 次小档
        assertRemaining(mediumQuota, 0, 1, true, 0, 0, 1, 1);
        // 晚间用掉该折算小档后归零
        assertRemaining(mediumQuota, 0, 2, true, 1, 0, 0, 0);
    }

    @Test
    public void midDaySwitch_fromAllDayUsedToShortSchedule_clampsToZero() {
        LeisureTimeManager.DailyLeisureQuota shortQuota =
                LeisureTimeManager.computeDailyQuota(true, 3 * 60);
        assertRemaining(shortQuota, 2, 0, false, 0, 0, 0, 0);
    }

    @Test
    public void constraintHints_zeroAndShortSchedule_hideHints() {
        LeisureTimeManager.DailyLeisureQuota zeroQuota =
                LeisureTimeManager.computeDailyQuota(true, 0);
        assertHints(zeroQuota, 0, 0, false, 0, "", "");

        LeisureTimeManager.DailyLeisureQuota shortQuota =
                LeisureTimeManager.computeDailyQuota(true, 6 * 60);
        // 1~8h 共享 1 次：未用和已用完均不显示多余约束提示
        assertHints(shortQuota, 0, 0, false, 0, "", "");
        assertHints(shortQuota, 1, 0, false, 0, "", "");
        assertHints(shortQuota, 0, 1, false, 0, "", "");
    }

    @Test
    public void constraintHints_mediumSchedule_showOnlyStricterTierConstraints() {
        LeisureTimeManager.DailyLeisureQuota mediumQuota =
                LeisureTimeManager.computeDailyQuota(true, 16 * 60);
        // 2/2 未使用：大档无额外限制，小档受单档上限约束显示「最多1次」
        assertHints(mediumQuota, 0, 0, false, 0, "", "最多1次");
        // 用掉 1 次大档 -> 剩 1/2，两档均可用完剩余池
        assertHints(mediumQuota, 1, 0, false, 0, "", "");
        // 用掉 1 次小档 -> 剩 1/2，小档已达单档上限
        assertHints(mediumQuota, 0, 1, false, 0, "", "已达上限");
        // 用完 2/2 -> 总池耗尽不再展示单档提示
        assertHints(mediumQuota, 2, 0, false, 0, "", "");
        assertHints(mediumQuota, 1, 1, false, 0, "", "");
    }

    @Test
    public void constraintHints_allDayAndLongSchedule_showCapsAndReachedState() {
        LeisureTimeManager.DailyLeisureQuota allDay =
                LeisureTimeManager.computeDailyQuota(false, 0);
        LeisureTimeManager.DailyLeisureQuota longQuota =
                LeisureTimeManager.computeDailyQuota(true, 18 * 60);

        for (LeisureTimeManager.DailyLeisureQuota quota :
                new LeisureTimeManager.DailyLeisureQuota[] { allDay, longQuota }) {
            assertHints(quota, 0, 0, false, 0, "最多2次", "最多1次");
            assertHints(quota, 1, 0, false, 0, "最多2次", "最多1次");
            assertHints(quota, 2, 0, false, 0, "已达上限", "");
            assertHints(quota, 0, 1, false, 0, "", "已达上限");
        }
    }

    @Test
    public void constraintHints_eveningCap_distinguishesEveningBlockFromCapReached() {
        LeisureTimeManager.DailyLeisureQuota mediumQuota =
                LeisureTimeManager.computeDailyQuota(true, 16 * 60);
        // 晚间大档未达单档上限 -> 显示「晚间禁用」
        assertHints(mediumQuota, 0, 0, true, 0, "晚间禁用", "");

        LeisureTimeManager.DailyLeisureQuota allDay =
                LeisureTimeManager.computeDailyQuota(false, 0);
        // 晚间大档日间已达单档上限 -> 显示「已达上限」
        assertHints(allDay, 2, 0, true, 0, "已达上限", "");
        // 晚间总额度耗尽 -> 两档均隐藏提示
        assertHints(mediumQuota, 0, 1, true, 1, "", "");
    }

    private static void assertHints(
            LeisureTimeManager.DailyLeisureQuota quota,
            int largeUsed,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmShortUsed,
            String expectedLargeHint,
            String expectedShortHint) {
        int totalRemaining = LeisureTimeManager.computeTotalRelaxedRemaining(
                quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed);
        int largeRemaining = LeisureTimeManager.computeLargeRemaining(
                quota, largeUsed, shortUsed, inEveningCap);
        int shortRemaining = LeisureTimeManager.computeShortRemaining(
                quota, largeUsed, shortUsed, inEveningCap, postEightPmShortUsed);
        assertEquals(
                expectedLargeHint,
                LeisureTimeManager.resolveRelaxedTierConstraintHint(
                        totalRemaining,
                        largeRemaining,
                        quota.relaxedLargeLimit,
                        largeUsed,
                        true,
                        inEveningCap));
        assertEquals(
                expectedShortHint,
                LeisureTimeManager.resolveRelaxedTierConstraintHint(
                        totalRemaining,
                        shortRemaining,
                        quota.relaxedShortLimit,
                        shortUsed,
                        false,
                        inEveningCap));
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
                        quota, largeUsed, shortUsed, inEveningCap));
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
