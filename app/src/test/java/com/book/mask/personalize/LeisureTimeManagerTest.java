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
        assertFalse(allDay.isRelaxedQuotaReduced());
        assertEquals(ScheduleRule.MINUTES_PER_DAY, allDay.todayScheduledMinutes);
        assertQuota(allDay, 3, 2, 1, 3);

        LeisureTimeManager.DailyLeisureQuota zeroMinutes =
                LeisureTimeManager.computeDailyQuota(true, 0);
        assertTrue(zeroMinutes.scheduleModeEnabled);
        assertTrue(zeroMinutes.isRelaxedQuotaReduced());
        assertQuota(zeroMinutes, 0, 0, 0, 0);

        LeisureTimeManager.DailyLeisureQuota shortMin =
                LeisureTimeManager.computeDailyQuota(true, 1);
        assertTrue(shortMin.isRelaxedQuotaReduced());
        assertQuota(shortMin, 1, 1, 1, 3);

        LeisureTimeManager.DailyLeisureQuota shortMax =
                LeisureTimeManager.computeDailyQuota(true, 8 * 60);
        assertTrue(shortMax.isRelaxedQuotaReduced());
        assertQuota(shortMax, 1, 1, 1, 3);

        LeisureTimeManager.DailyLeisureQuota mediumMin =
                LeisureTimeManager.computeDailyQuota(true, 8 * 60 + 1);
        assertTrue(mediumMin.isRelaxedQuotaReduced());
        assertQuota(mediumMin, 2, 2, 1, 3);

        LeisureTimeManager.DailyLeisureQuota mediumMax =
                LeisureTimeManager.computeDailyQuota(true, 16 * 60);
        assertTrue(mediumMax.isRelaxedQuotaReduced());
        assertQuota(mediumMax, 2, 2, 1, 3);

        LeisureTimeManager.DailyLeisureQuota longMin =
                LeisureTimeManager.computeDailyQuota(true, 16 * 60 + 1);
        assertFalse(longMin.isRelaxedQuotaReduced());
        assertQuota(longMin, 3, 2, 1, 3);

        LeisureTimeManager.DailyLeisureQuota fullDaySchedule =
                LeisureTimeManager.computeDailyQuota(true, 24 * 60);
        assertFalse(fullDaySchedule.isRelaxedQuotaReduced());
        assertQuota(fullDaySchedule, 3, 2, 1, 3);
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

    @Test
    public void relaxedRemainingDisplay_coversEveningCapSharedPoolAndNormalCases() {
        LeisureTimeManager.DailyLeisureQuota allDay =
                LeisureTimeManager.computeDailyQuota(false, 0);
        // 全天日间 0/1/2/3 次已用，均无后缀
        assertRemainingDisplay(allDay, false, false, 0, false, 0, 3, 3, "剩余 3/3 次", "", false, false);
        assertRemainingDisplay(allDay, true, false, 0, false, 0, 2, 3, "剩余 2/3 次", "", false, false);
        assertRemainingDisplay(allDay, true, true, 0, false, 0, 1, 3, "剩余 1/3 次", "", false, false);
        assertRemainingDisplay(allDay, true, true, 1, false, 0, 0, 3, "剩余 0/3 次", "", false, false);

        // 全天晚间：0 已用、大档 1 已用（截图场景）
        assertRemainingDisplay(
                allDay, false, false, 0, true, 0, 1, 3,
                "剩余 1/3 次", "20点后限1次，任选1档", true, false);
        assertRemainingDisplay(
                allDay, true, false, 0, true, 0, 1, 3,
                "剩余 1/3 次", "20点后限1次，任选1档", true, false);
        // 全天晚间：两大档均已用，仅剩小档，未被晚间进一步压缩
        assertRemainingDisplay(
                allDay, true, true, 0, true, 0, 1, 3,
                "剩余 1/3 次", "", false, false);
        // 全天晚间：晚间已消费 1 次后
        assertRemainingDisplay(
                allDay, true, false, 0, true, 1, 0, 3,
                "剩余 0/3 次", "20点后限1次，已用完", true, true);
        // 全天晚间：日间 3 次已全用完
        assertRemainingDisplay(
                allDay, true, true, 1, true, 0, 0, 3,
                "剩余 0/3 次", "", false, false);

        // 1~8h 短时段
        LeisureTimeManager.DailyLeisureQuota shortQuota =
                LeisureTimeManager.computeDailyQuota(true, 4 * 60);
        assertRemainingDisplay(
                shortQuota, false, false, 0, false, 0, 1, 1,
                "剩余 1/1 次", "任选1档", false, false);
        assertRemainingDisplay(
                shortQuota, false, false, 0, true, 0, 1, 1,
                "剩余 1/1 次", "任选1档", false, false);
        assertRemainingDisplay(
                shortQuota, false, false, 1, true, 1, 0, 1,
                "剩余 0/1 次", "", false, false);

        // 8~16h 中时段
        LeisureTimeManager.DailyLeisureQuota mediumQuota =
                LeisureTimeManager.computeDailyQuota(true, 10 * 60);
        assertRemainingDisplay(
                mediumQuota, false, false, 0, false, 0, 2, 2,
                "剩余 2/2 次", "任选2档", false, false);
        assertRemainingDisplay(
                mediumQuota, false, false, 1, false, 0, 1, 2,
                "剩余 1/2 次", "任选1档", false, false);
        assertRemainingDisplay(
                mediumQuota, false, false, 0, true, 0, 1, 2,
                "剩余 1/2 次", "20点后限1次，任选1档", true, false);
        assertRemainingDisplay(
                mediumQuota, true, false, 0, true, 1, 0, 2,
                "剩余 0/2 次", "20点后限1次，已用完", true, true);

        // 0 分钟时段
        LeisureTimeManager.DailyLeisureQuota zeroQuota =
                LeisureTimeManager.computeDailyQuota(true, 0);
        assertRemainingDisplay(
                zeroQuota, false, false, 0, false, 0, 0, 0,
                "剩余 0/0 次", "", false, false);
    }

    private static void assertRemainingDisplay(
            LeisureTimeManager.DailyLeisureQuota quota,
            boolean large1Used,
            boolean large2Used,
            int shortUsed,
            boolean inEveningCap,
            int postEightPmUsed,
            int expectedRemaining,
            int expectedLimit,
            String expectedBase,
            String expectedSuffix,
            boolean expectedEveningCapped,
            boolean expectedEveningExhausted) {
        LeisureTimeManager.RelaxedRemainingDisplay display =
                LeisureTimeManager.resolveRelaxedRemainingDisplay(
                        quota, large1Used, large2Used, shortUsed, inEveningCap, postEightPmUsed);
        assertEquals(expectedRemaining, display.remainingCount);
        assertEquals(expectedLimit, display.dailyLimit);
        assertEquals(expectedBase, display.baseText);
        assertEquals(expectedSuffix, display.suffixText);
        assertEquals(expectedEveningCapped, display.eveningCapped);
        assertEquals(expectedEveningExhausted, display.eveningExhausted);
        String expectedFull = expectedSuffix.isEmpty()
                ? expectedBase
                : expectedBase + " · " + expectedSuffix;
        assertEquals(expectedFull, display.fullText());
    }

    @Test
    public void elasticCooldown_tracksLastTargetAppStayWithinSession() {
        long cooldown = LeisureTimeManager.RELAXED_TRIGGER_COOLDOWN_MILLIS;
        long t0 = 1_700_000_000_000L;
        long windowEnd = t0 + 60 * 60_000L;

        // 1. 首次激活写入 t0 + 3h；10 分钟后离开目标 APP，推进到 leave1 + 3h
        long cooldownUntil = t0 + cooldown;
        long leave1 = t0 + 10 * 60_000L;
        cooldownUntil = LeisureTimeManager.computeUpdatedCooldownUntil(
                cooldownUntil, leave1, leave1);
        assertEquals(leave1 + cooldown, cooldownUntil);

        // 2. 再次进入并在 35 分钟时离开：单调推进到最后一次离开时刻 + 3h
        long reenter = t0 + 25 * 60_000L;
        cooldownUntil = LeisureTimeManager.computeUpdatedCooldownUntil(
                cooldownUntil, reenter, reenter);
        assertEquals(reenter + cooldown, cooldownUntil);
        long leave2 = t0 + 35 * 60_000L;
        cooldownUntil = LeisureTimeManager.computeUpdatedCooldownUntil(
                cooldownUntil, leave2, leave2);
        assertEquals(leave2 + cooldown, cooldownUntil);
        // 若后续未再进入直至窗口在离开态结束，不调用推进时冷却起点严格停留在 leave2
        assertEquals(leave2 + cooldown, cooldownUntil);

        // 3. 在目标 APP 内用尽剩余可用时长（定时器延迟 50ms 或进程重启延迟 30 分钟结算）：
        // 精确收敛到 runningSince + clampedStoredQuota，不多算会话结束后的额外时间
        long runningSince = t0 + 20 * 60_000L;
        long storedQuotaMs = 15 * 60_000L;
        long quotaEnd = runningSince + storedQuotaMs;
        assertEquals(
                quotaEnd,
                LeisureTimeManager.resolveWindowInAppLastStayMillis(
                        quotaEnd + 50L, windowEnd, runningSince, storedQuotaMs));
        assertEquals(
                quotaEnd,
                LeisureTimeManager.resolveWindowInAppLastStayMillis(
                        quotaEnd + 30 * 60_000L, windowEnd, runningSince, storedQuotaMs));
        long settledFromQuota = LeisureTimeManager.computeUpdatedCooldownUntil(
                runningSince + cooldown, quotaEnd, quotaEnd + 30 * 60_000L);
        assertEquals(quotaEnd + cooldown, settledFromQuota);

        // 4. 在目标 APP 内撞上总窗口截止（剩余额度大于剩余窗口，且结算延迟）：
        // 精确收敛到 windowEnd
        long lateRunningSince = t0 + 50 * 60_000L;
        long generousQuotaMs = 20 * 60_000L;
        assertEquals(
                windowEnd,
                LeisureTimeManager.resolveWindowInAppLastStayMillis(
                        windowEnd + 10 * 60_000L, windowEnd, lateRunningSince, generousQuotaMs));
        long settledFromWindow = LeisureTimeManager.computeUpdatedCooldownUntil(
                lateRunningSince + cooldown, windowEnd, windowEnd + 10 * 60_000L);
        assertEquals(windowEnd + cooldown, settledFromWindow);

        // 5. 轻微时钟抖动（now < runningSince）与系统时钟大幅回拨钳制
        long jitterNow = runningSince - 200L;
        assertEquals(
                jitterNow,
                LeisureTimeManager.resolveWindowInAppLastStayMillis(
                        jitterNow, windowEnd, runningSince, storedQuotaMs));
        assertEquals(
                jitterNow + cooldown,
                LeisureTimeManager.computeUpdatedCooldownUntil(
                        t0 + cooldown, runningSince, jitterNow));
        long rollbackNow = t0 - 2 * 60 * 60_000L;
        assertEquals(
                rollbackNow + cooldown,
                LeisureTimeManager.computeUpdatedCooldownUntil(
                        leave2 + cooldown, rollbackNow, rollbackNow));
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
