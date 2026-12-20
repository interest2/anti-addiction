package com.book.mask.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MottoColorUtilsTest {

    @Test
    public void parseHexColor_supportsSixDigitHex() {
        assertEquals(Integer.valueOf(0xFFFF5722), MottoColorUtils.parseHexColor("#FF5722"));
        assertEquals(Integer.valueOf(0xFFFF5722), MottoColorUtils.parseHexColor("ff5722"));
        assertEquals(Integer.valueOf(0xFF00AABB), MottoColorUtils.parseHexColor("  #00aabb  "));
    }

    @Test
    public void parseHexColor_supportsThreeDigitHex() {
        assertEquals(Integer.valueOf(0xFFFF00AA), MottoColorUtils.parseHexColor("#f0a"));
        assertEquals(Integer.valueOf(0xFF00FF88), MottoColorUtils.parseHexColor("0F8"));
    }

    @Test
    public void parseHexColor_rejectsInvalidInputs() {
        assertNull(MottoColorUtils.parseHexColor(null));
        assertNull(MottoColorUtils.parseHexColor(""));
        assertNull(MottoColorUtils.parseHexColor("   "));
        assertNull(MottoColorUtils.parseHexColor("#12"));
        assertNull(MottoColorUtils.parseHexColor("#12345"));
        assertNull(MottoColorUtils.parseHexColor("#1234567"));
        assertNull(MottoColorUtils.parseHexColor("#GGGGGG"));
        assertNull(MottoColorUtils.parseHexColor("XYZ"));
    }

    @Test
    public void formatHexColorAndDigits_masksAlphaChannel() {
        assertEquals("#FF5722", MottoColorUtils.formatHexColor(0x80FF5722));
        assertEquals("00AABB", MottoColorUtils.formatHexDigits(0x1200AABB));
        assertEquals("#000000", MottoColorUtils.formatHexColor(0xFF000000));
    }

    @Test
    public void normalizeOpaqueColor_setsFullAlpha() {
        assertEquals(0xFF123456, MottoColorUtils.normalizeOpaqueColor(0x00123456));
        assertEquals(0xFF123456, MottoColorUtils.normalizeOpaqueColor(0x80123456));
        assertEquals(0xFF123456, MottoColorUtils.normalizeOpaqueColor(0xFF123456));
    }

    @Test
    public void isLightColor_distinguishesLightAndDarkColors() {
        assertFalse(MottoColorUtils.isLightColor(0xFF000000));
        assertFalse(MottoColorUtils.isLightColor(0xFF12233D));
        assertTrue(MottoColorUtils.isLightColor(0xFFFFFFFF));
        assertTrue(MottoColorUtils.isLightColor(0xFFFFFF00));
    }

    @Test
    public void containsColor_matchesPresetsIgnoringAlpha() {
        int[] presets = {0xFF000000, 0xFFF44336, 0xFF2196F3};
        assertTrue(MottoColorUtils.containsColor(presets, 0xFFF44336));
        assertTrue(MottoColorUtils.containsColor(presets, 0x002196F3));
        assertFalse(MottoColorUtils.containsColor(presets, 0xFF123456));
        assertFalse(MottoColorUtils.containsColor(null, 0xFF000000));
    }
}
