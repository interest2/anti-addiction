package com.book.mask.ui;

import static org.junit.Assert.assertEquals;

import com.book.mask.personalize.LeisureTimeManager;

import org.junit.Test;

public class SettingsDialogManagerScheduleNoticeTest {

    @Test
    public void buildLeisureScheduleNoticeText_returnsEmptyWhenQuotaNullOrNotReduced() {
        assertEquals("", SettingsDialogManager.buildLeisureScheduleNoticeText(null));
        assertEquals(
                "",
                SettingsDialogManager.buildLeisureScheduleNoticeText(
                        createQuota(false, 24 * 60)));
        assertEquals(
                "",
                SettingsDialogManager.buildLeisureScheduleNoticeText(
                        createQuota(true, 16 * 60 + 1)));
        assertEquals(
                "",
                SettingsDialogManager.buildLeisureScheduleNoticeText(
                        createQuota(true, 18 * 60)));
        assertEquals(
                "",
                SettingsDialogManager.buildLeisureScheduleNoticeText(
                        createQuota(true, 24 * 60)));
    }

    @Test
    public void buildLeisureScheduleNoticeText_returnsNoticeWhenRelaxedQuotaReduced() {
        assertEquals(
                "指定时段生效中（今日防沉迷 0 分钟），免答题额度已按时长适配",
                SettingsDialogManager.buildLeisureScheduleNoticeText(createQuota(true, 0)));
        assertEquals(
                "指定时段生效中（今日防沉迷 6 小时），免答题额度已按时长适配",
                SettingsDialogManager.buildLeisureScheduleNoticeText(createQuota(true, 6 * 60)));
        assertEquals(
                "指定时段生效中（今日防沉迷 16 小时），免答题额度已按时长适配",
                SettingsDialogManager.buildLeisureScheduleNoticeText(createQuota(true, 16 * 60)));
    }

    private static LeisureTimeManager.DailyLeisureQuota createQuota(
            boolean scheduleEnabled, int todayScheduledMinutes) {
        return LeisureTimeManager.computeDailyQuota(scheduleEnabled, todayScheduledMinutes);
    }
}
