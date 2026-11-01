package com.book.mask.config;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class ChallengeTypeTest {

    @Test
    public void optionsKeepConfiguredOrder() {
        assertArrayEquals(
                new ChallengeType[]{
                        ChallengeType.ARITHMETIC,
                        ChallengeType.REASONING,
                        ChallengeType.MIXED
                },
                ChallengeType.values());
    }

    @Test
    public void preferenceValuesRoundTrip() {
        for (ChallengeType type : ChallengeType.values()) {
            assertEquals(type, ChallengeType.fromPreferenceValue(type.getPreferenceValue()));
        }
    }

    @Test
    public void removedOrUnknownPreferenceValuesFallBackToArithmetic() {
        // 历史版本 / 备份文件里可能保存过已下线的题型
        for (String legacy : new String[]{
                "english_reading", "listening", "retelling", "listening_retelling", "unknown", ""}) {
            assertEquals(legacy, ChallengeType.ARITHMETIC, ChallengeType.fromPreferenceValue(legacy));
        }
        assertEquals(ChallengeType.ARITHMETIC, ChallengeType.fromPreferenceValue(null));
    }

    @Test
    public void requestTypesFollowCurrentProtocol() {
        assertEquals(0, ChallengeType.ARITHMETIC.getRequestType());
        assertEquals(1, ChallengeType.MIXED.getRequestType());
        assertEquals(2, ChallengeType.REASONING.getRequestType());
    }
}
