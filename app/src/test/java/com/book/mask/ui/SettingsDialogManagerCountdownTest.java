package com.book.mask.ui;

import static org.junit.Assert.assertEquals;

import java.util.Calendar;

import org.junit.Test;

public class SettingsDialogManagerCountdownTest {

    @Test
    public void buildRelaxedWindowExpiryText_formatsExpiryWithoutRemainingCountdown() {
        Calendar calendar = Calendar.getInstance();
        calendar.set(2026, Calendar.DECEMBER, 26, 18, 5, 0);
        calendar.set(Calendar.MILLISECOND, 0);

        assertEquals(
                "18:05 到期",
                SettingsDialogManager.buildRelaxedWindowExpiryText(calendar.getTimeInMillis()));
    }

    @Test
    public void buildRelaxedWindowExpiryText_returnsEmptyForNonPositiveTimestamp() {
        assertEquals("", SettingsDialogManager.buildRelaxedWindowExpiryText(0L));
        assertEquals("", SettingsDialogManager.buildRelaxedWindowExpiryText(-1L));
    }
}
