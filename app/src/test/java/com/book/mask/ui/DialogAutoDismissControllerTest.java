package com.book.mask.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
}
