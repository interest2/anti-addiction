package com.book.mask.ui;

import static org.junit.Assert.assertEquals;

import com.book.mask.personalize.AnswerOverviewRecord;

import org.junit.Test;

public class SettingsDialogManagerRecordDetailTest {

    @Test
    public void resolveRecordDetailLineSp_bumpsFontSizeForArithmeticOnly() {
        assertEquals(14, SettingsDialogManager.resolveRecordDetailLineSp(
                AnswerOverviewRecord.TYPE_ARITHMETIC));
        assertEquals(13, SettingsDialogManager.resolveRecordDetailLineSp(
                AnswerOverviewRecord.TYPE_REASONING));
        assertEquals(13, SettingsDialogManager.resolveRecordDetailLineSp(
                AnswerOverviewRecord.TYPE_MIXED));
        assertEquals(13, SettingsDialogManager.resolveRecordDetailLineSp(
                AnswerOverviewRecord.TYPE_CHALLENGE));
        assertEquals(13, SettingsDialogManager.resolveRecordDetailLineSp(null));
    }
}
