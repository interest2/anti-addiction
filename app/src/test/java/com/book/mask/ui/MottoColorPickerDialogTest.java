package com.book.mask.ui;

import static org.junit.Assert.assertEquals;

import com.book.mask.personalize.AppSettingsManager;

import org.junit.Test;

public class MottoColorPickerDialogTest {

    @Test
    public void resolvePreviewFontSizeSp_preservesValuesInRange() {
        assertEquals(12, MottoColorPickerDialog.resolvePreviewFontSizeSp(12));
        assertEquals(18, MottoColorPickerDialog.resolvePreviewFontSizeSp(18));
        assertEquals(26, MottoColorPickerDialog.resolvePreviewFontSizeSp(26));
        assertEquals(32, MottoColorPickerDialog.resolvePreviewFontSizeSp(32));
    }

    @Test
    public void resolvePreviewFontSizeSp_clampsPositiveOutOfRangeValues() {
        assertEquals(
                AppSettingsManager.MIN_STRICT_REMINDER_FONT_SIZE,
                MottoColorPickerDialog.resolvePreviewFontSizeSp(1));
        assertEquals(
                AppSettingsManager.MIN_STRICT_REMINDER_FONT_SIZE,
                MottoColorPickerDialog.resolvePreviewFontSizeSp(11));
        assertEquals(
                AppSettingsManager.MAX_STRICT_REMINDER_FONT_SIZE,
                MottoColorPickerDialog.resolvePreviewFontSizeSp(33));
        assertEquals(
                AppSettingsManager.MAX_STRICT_REMINDER_FONT_SIZE,
                MottoColorPickerDialog.resolvePreviewFontSizeSp(100));
    }

    @Test
    public void resolvePreviewFontSizeSp_fallsBackToDefaultForNonPositiveValues() {
        assertEquals(
                AppSettingsManager.DEFAULT_STRICT_REMINDER_FONT_SIZE,
                MottoColorPickerDialog.resolvePreviewFontSizeSp(0));
        assertEquals(
                AppSettingsManager.DEFAULT_STRICT_REMINDER_FONT_SIZE,
                MottoColorPickerDialog.resolvePreviewFontSizeSp(-10));
    }
}
