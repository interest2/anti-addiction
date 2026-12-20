package com.book.mask.floating;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.book.mask.constant.Const;
import com.book.mask.personalize.AppSettingsManager;
import com.book.mask.ui.AppThemeManager;
import com.book.mask.util.DateUtils;

import org.junit.Test;

public class FloatingWindowTypographyLogicTest {

    @Test
    public void resolveFloatingGoalParts_handlesNullDays() {
        assertNull(DateUtils.resolveFloatingGoalParts(null, "考研"));
    }

    @Test
    public void resolveFloatingGoalParts_formatsNormalDays() {
        DateUtils.FloatingGoalParts parts = DateUtils.resolveFloatingGoalParts(128, "考研");
        assertNotNull(parts);
        assertEquals("距离「考研」还有 ", parts.prefix);
        assertEquals("128", parts.dayNumber);
        assertEquals(" 天", parts.suffix);
        assertEquals("距离「考研」还有 128 天", parts.fullText());
        assertFalse(parts.urgent);
    }

    @Test
    public void resolveFloatingGoalParts_marksUrgentWhenLessThanTenDays() {
        DateUtils.FloatingGoalParts parts = DateUtils.resolveFloatingGoalParts(6, "考研");
        assertNotNull(parts);
        assertEquals("距离「考研」还有 6 天", parts.fullText());
        assertTrue(parts.urgent);
    }

    @Test
    public void resolveFloatingGoalParts_formatsDueToday() {
        DateUtils.FloatingGoalParts parts = DateUtils.resolveFloatingGoalParts(0, "考研");
        assertNotNull(parts);
        assertEquals("今天是考研的完成日期", parts.fullText());
        assertNull(parts.dayNumber);
        assertTrue(parts.urgent);
    }

    @Test
    public void resolveFloatingGoalParts_formatsOverdue() {
        DateUtils.FloatingGoalParts parts = DateUtils.resolveFloatingGoalParts(-3, "考研");
        assertNotNull(parts);
        assertEquals("考研已过期 ", parts.prefix);
        assertEquals("3", parts.dayNumber);
        assertEquals(" 天", parts.suffix);
        assertEquals("考研已过期 3 天", parts.fullText());
        assertTrue(parts.urgent);
    }

    @Test
    public void resolveFloatingGoalParts_truncatesLongGoalAndFallbacksUnset() {
        DateUtils.FloatingGoalParts truncated = DateUtils.resolveFloatingGoalParts(15, "今年一定顺利上岸");
        assertNotNull(truncated);
        assertEquals("距离「今年一定顺利…」还有 15 天", truncated.fullText());

        DateUtils.FloatingGoalParts fallback = DateUtils.resolveFloatingGoalParts(15, Const.TARGET_TO_BE_SET);
        assertNotNull(fallback);
        assertEquals("距离「目标」还有 15 天", fallback.fullText());
    }

    @Test
    public void adaptMottoColor_adaptsDarkColorsOnlyInDarkTheme() {
        assertEquals(0xFF5C5852, AppThemeManager.adaptMottoColor(false, 0xFF5C5852));
        assertEquals(0xFF000000, AppThemeManager.adaptMottoColor(false, 0xFF000000));
        assertEquals(0xFF3F51B5, AppThemeManager.adaptMottoColor(false, 0xFF3F51B5));

        assertEquals(0xFF9AA2AE, AppThemeManager.adaptMottoColor(true, 0xFF5C5852));
        assertEquals(0xFFE8EAED, AppThemeManager.adaptMottoColor(true, 0xFF000000));
        assertEquals(0xFF7986CB, AppThemeManager.adaptMottoColor(true, 0xFF3F51B5));
        assertEquals(0xFFF44336, AppThemeManager.adaptMottoColor(true, 0xFFF44336));
    }

    @Test
    public void defaultStrictReminderStyle_usesRedAnd26Sp() {
        assertEquals(26, AppSettingsManager.DEFAULT_STRICT_REMINDER_FONT_SIZE);
        assertEquals(0xFFF44336, AppSettingsManager.DEFAULT_STRICT_REMINDER_FONT_COLOR);
    }

    @Test
    public void leisureModeVisibility_showsStrictReminderOnlyOutsideLeisureMode() {
        assertFalse(FloatingWindowManager.shouldShowLeisureReminder(false, false));
        assertTrue(FloatingWindowManager.shouldShowStrictReminder(false, false));
        assertTrue(FloatingWindowManager.shouldShowUnlockDurationHint(false, false));

        assertTrue(FloatingWindowManager.shouldShowLeisureReminder(true, false));
        assertFalse(FloatingWindowManager.shouldShowStrictReminder(true, false));
        assertFalse(FloatingWindowManager.shouldShowUnlockDurationHint(true, false));

        assertTrue(FloatingWindowManager.shouldShowLeisureReminder(false, true));
        assertFalse(FloatingWindowManager.shouldShowStrictReminder(false, true));
        assertFalse(FloatingWindowManager.shouldShowUnlockDurationHint(false, true));

        assertTrue(FloatingWindowManager.shouldShowLeisureReminder(true, true));
        assertFalse(FloatingWindowManager.shouldShowStrictReminder(true, true));
        assertFalse(FloatingWindowManager.shouldShowUnlockDurationHint(true, true));
    }

    @Test
    public void leisureFirstCloseDelay_appliesOnlyToArmedFirstApp() {
        assertEquals(5, FloatingWindowManager.LEISURE_FIRST_CLOSE_DELAY_SECONDS);
        assertFalse(FloatingWindowManager.shouldRequireLeisureCloseDelay(false, false));
        assertTrue(FloatingWindowManager.shouldRequireLeisureCloseDelay(true, false));
        assertFalse(FloatingWindowManager.shouldRequireLeisureCloseDelay(false, true));
        assertFalse(FloatingWindowManager.shouldRequireLeisureCloseDelay(true, true));
    }
}
