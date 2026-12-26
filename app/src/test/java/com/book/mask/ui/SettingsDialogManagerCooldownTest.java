package com.book.mask.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SettingsDialogManagerCooldownTest {

    @Test
    public void buildRelaxedCooldownMessage_usesGenericMessageAtOrAboveThirtyMinutes() {
        assertEquals(
                "还在 3h 冷却期内",
                SettingsDialogManager.buildRelaxedCooldownMessage(30 * 60_000L));
        assertEquals(
                "还在 3h 冷却期内",
                SettingsDialogManager.buildRelaxedCooldownMessage(29 * 60_000L + 1L));
        assertEquals(
                "还在 3h 冷却期内",
                SettingsDialogManager.buildRelaxedCooldownMessage(2 * 60 * 60_000L));
    }

    @Test
    public void buildRelaxedCooldownMessage_usesExactMinutesBelowThirtyMinutes() {
        assertEquals(
                "距冷却期结束还剩 29 分钟",
                SettingsDialogManager.buildRelaxedCooldownMessage(29 * 60_000L));
        assertEquals(
                "距冷却期结束还剩 16 分钟",
                SettingsDialogManager.buildRelaxedCooldownMessage(15 * 60_000L + 30_000L));
        assertEquals(
                "距冷却期结束还剩 1 分钟",
                SettingsDialogManager.buildRelaxedCooldownMessage(60_000L));
        assertEquals(
                "距冷却期结束还剩 1 分钟",
                SettingsDialogManager.buildRelaxedCooldownMessage(1L));
    }
}
