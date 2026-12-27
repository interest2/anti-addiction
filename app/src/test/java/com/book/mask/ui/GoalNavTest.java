package com.book.mask.ui;

import static org.junit.Assert.assertEquals;

import com.book.mask.constant.Const;

import org.junit.Test;

public class GoalNavTest {

    @Test
    public void formatStrictReminderPreview_blankOrNull_returnsDefault() {
        assertEquals(Const.DEFAULT_STRICT_REMINDER, GoalNav.formatStrictReminderPreview(null));
        assertEquals(Const.DEFAULT_STRICT_REMINDER, GoalNav.formatStrictReminderPreview(""));
        assertEquals(Const.DEFAULT_STRICT_REMINDER, GoalNav.formatStrictReminderPreview("   \t\r\n\n  "));
    }

    @Test
    public void formatStrictReminderPreview_singleLine_returnsTrimmedLine() {
        assertEquals("保持专注", GoalNav.formatStrictReminderPreview("  保持专注  "));
    }

    @Test
    public void formatStrictReminderPreview_twoLines_preservesBothLinesAndSkipsBlanks() {
        assertEquals("第一行\n第二行", GoalNav.formatStrictReminderPreview("第一行\n第二行"));
        assertEquals("第一行\n第二行", GoalNav.formatStrictReminderPreview("  第一行  \r\n  第二行  "));
        assertEquals("第一行\n第二行", GoalNav.formatStrictReminderPreview("第一行\r第二行"));
        assertEquals("第一行\n第二行", GoalNav.formatStrictReminderPreview("\n第一行\n\n   \r\n第二行\n"));
    }

    @Test
    public void formatStrictReminderPreview_threeOrMoreLines_keepsFirstTwoWithEllipsis() {
        assertEquals("第一行\n第二行…", GoalNav.formatStrictReminderPreview("第一行\n第二行\n第三行"));
        assertEquals("第一行\n第二行…", GoalNav.formatStrictReminderPreview("第一行\n\n第二行\r\n\r\n第三行\n第四行"));
    }

    @Test
    public void formatStrictReminderPreview_threeOrMoreLines_doesNotDuplicateEllipsis() {
        assertEquals("第一行\n第二行…", GoalNav.formatStrictReminderPreview("第一行\n第二行…\n第三行"));
        assertEquals("第一行\n第二行...", GoalNav.formatStrictReminderPreview("第一行\n第二行...\n第三行"));
    }
}
