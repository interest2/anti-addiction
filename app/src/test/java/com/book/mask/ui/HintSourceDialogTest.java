package com.book.mask.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HintSourceDialogTest {

    @Test
    public void formatCustomPreview_handlesNullEmptyAndWhitespace() {
        assertEquals("", HintSourceDialog.formatCustomPreview(null));
        assertEquals("", HintSourceDialog.formatCustomPreview(""));
        assertEquals("", HintSourceDialog.formatCustomPreview("   \t\r\n  "));
    }

    @Test
    public void formatCustomPreview_trimsAndCollapsesNewlines() {
        assertEquals("保持专注", HintSourceDialog.formatCustomPreview("  保持专注  "));
        assertEquals("第一行 第二行", HintSourceDialog.formatCustomPreview("第一行\n第二行"));
        assertEquals("第一行 第二行 第三行", HintSourceDialog.formatCustomPreview("  第一行\r\n\r\n第二行\n第三行  "));
    }
}
