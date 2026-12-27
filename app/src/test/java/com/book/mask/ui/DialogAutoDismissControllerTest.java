package com.book.mask.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.book.mask.constant.Const;

import org.junit.Test;

public class DialogAutoDismissControllerTest {

    @Test
    public void computeRemainingMs_clampsOverdueToZero() {
        assertEquals(5000L, DialogAutoDismissController.computeRemainingMs(15_000L, 10_000L));
        assertEquals(0L, DialogAutoDismissController.computeRemainingMs(10_000L, 10_000L));
        assertEquals(0L, DialogAutoDismissController.computeRemainingMs(9_000L, 10_000L));
    }

    @Test
    public void computeExtendedDeadline_onlyMovesForward() {
        assertEquals(20_000L, DialogAutoDismissController.computeExtendedDeadline(15_000L, 20_000L));
        assertEquals(15_000L, DialogAutoDismissController.computeExtendedDeadline(15_000L, 10_000L));
        assertEquals(15_000L, DialogAutoDismissController.computeExtendedDeadline(15_000L, 15_000L));
    }

    @Test
    public void shouldDismissSilently_requiresNonForcedForegroundResumeForAnimation() {
        assertTrue(DialogAutoDismissController.shouldDismissSilently(true, true));
        assertTrue(DialogAutoDismissController.shouldDismissSilently(true, false));
        assertTrue(DialogAutoDismissController.shouldDismissSilently(false, false));
        assertFalse(DialogAutoDismissController.shouldDismissSilently(false, true));
    }

    @Test
    public void computeEarliestDeadline_handlesEmptyAndMultipleValues() {
        assertEquals(Long.MAX_VALUE, DialogAutoDismissController.computeEarliestDeadline());
        assertEquals(12_000L, DialogAutoDismissController.computeEarliestDeadline(12_000L));
        assertEquals(8_000L, DialogAutoDismissController.computeEarliestDeadline(15_000L, 8_000L, 20_000L));
    }

    @Test
    public void shouldSkipDefaultController_onlySkipsWhenDedicatedExists() {
        assertTrue(DialogAutoDismissController.shouldSkipDefaultController(true, true));
        assertFalse(DialogAutoDismissController.shouldSkipDefaultController(true, false));
        assertFalse(DialogAutoDismissController.shouldSkipDefaultController(false, true));
        assertFalse(DialogAutoDismissController.shouldSkipDefaultController(false, false));
    }

    @Test
    public void autoDismissTimeoutConstants_matchExpectedDurations() {
        assertEquals(10 * 60_000L, Const.DEFAULT_DIALOG_AUTO_DISMISS_MS);
        assertEquals(5 * 60_000L, Const.LEISURE_DIALOG_AUTO_DISMISS_MS);
        assertEquals(3 * 60_000L, Const.APP_CONFIG_DIALOG_AUTO_DISMISS_MS);
    }

    @Test
    public void shouldRestoreRecentsScreenshot_requiresCleanForegroundFocusState() {
        assertTrue(DialogAutoDismissController.shouldRestoreRecentsScreenshot(
                false, true, true, true, false));
        assertFalse(DialogAutoDismissController.shouldRestoreRecentsScreenshot(
                true, true, true, true, false));
        assertFalse(DialogAutoDismissController.shouldRestoreRecentsScreenshot(
                false, false, true, true, false));
        assertFalse(DialogAutoDismissController.shouldRestoreRecentsScreenshot(
                false, true, false, true, false));
        assertFalse(DialogAutoDismissController.shouldRestoreRecentsScreenshot(
                false, true, true, false, false));
        assertFalse(DialogAutoDismissController.shouldRestoreRecentsScreenshot(
                false, true, true, true, true));
    }

    @Test
    public void findActivity_returnsNullForNullContext() {
        assertNull(DialogAutoDismissController.findActivity(null));
    }
}
