package com.book.mask.personalize;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AnswerRecordRecorderTest {

    @Test
    public void computeElapsedSeconds_returnsZeroWhenNotStarted() {
        assertEquals(0, AnswerRecordRecorder.computeElapsedSeconds(0L, 5000L));
        assertEquals(0, AnswerRecordRecorder.computeElapsedSeconds(-100L, 5000L));
    }

    @Test
    public void computeElapsedSeconds_returnsAtLeastOneSecondWhenStarted() {
        assertEquals(1, AnswerRecordRecorder.computeElapsedSeconds(1000L, 1000L));
        assertEquals(1, AnswerRecordRecorder.computeElapsedSeconds(1000L, 1999L));
        assertEquals(1, AnswerRecordRecorder.computeElapsedSeconds(5000L, 4000L));
    }

    @Test
    public void computeElapsedSeconds_floorsWholeSeconds() {
        assertEquals(1, AnswerRecordRecorder.computeElapsedSeconds(1000L, 2000L));
        assertEquals(5, AnswerRecordRecorder.computeElapsedSeconds(1000L, 6500L));
        assertEquals(60, AnswerRecordRecorder.computeElapsedSeconds(10_000L, 70_999L));
    }

    @Test
    public void buildRecordPair_arithmeticPassed_matchesDetailAndOverview() {
        long timestamp = 1_700_000_000_000L;
        AnswerRecordRecorder.RecordPair pair = AnswerRecordRecorder.buildRecordPair(
                AnswerOverviewRecord.TYPE_ARITHMETIC,
                "123 + 456 = ?",
                "579",
                "579",
                true,
                timestamp,
                7);

        assertNotNull(pair);
        assertEquals(AnswerOverviewRecord.TYPE_ARITHMETIC, pair.detail.type);
        assertEquals(timestamp, pair.detail.timestamp);
        assertEquals("123 + 456 = ?", pair.detail.question);
        assertEquals("579", pair.detail.userAnswer);
        assertEquals("579", pair.detail.correctAnswer);
        assertTrue(pair.detail.passed);
        assertEquals(7, pair.detail.elapsedSeconds);

        assertEquals(AnswerOverviewRecord.TYPE_ARITHMETIC, pair.overview.type);
        assertEquals(timestamp, pair.overview.timestamp);
        assertTrue(pair.overview.passed);
        assertEquals(7, pair.overview.elapsedSeconds);
    }

    @Test
    public void buildRecordPair_arithmeticFailed_preservesWrongAnswer() {
        long timestamp = 1_700_000_001_234L;
        AnswerRecordRecorder.RecordPair pair = AnswerRecordRecorder.buildRecordPair(
                AnswerOverviewRecord.TYPE_ARITHMETIC,
                "20 × 30 = ?",
                "500",
                "600",
                false,
                timestamp,
                12);

        assertNotNull(pair);
        assertEquals(AnswerOverviewRecord.TYPE_ARITHMETIC, pair.detail.type);
        assertEquals("20 × 30 = ?", pair.detail.question);
        assertEquals("500", pair.detail.userAnswer);
        assertEquals("600", pair.detail.correctAnswer);
        assertFalse(pair.detail.passed);
        assertEquals(12, pair.detail.elapsedSeconds);

        assertEquals(pair.detail.type, pair.overview.type);
        assertEquals(pair.detail.timestamp, pair.overview.timestamp);
        assertEquals(pair.detail.passed, pair.overview.passed);
        assertEquals(pair.detail.elapsedSeconds, pair.overview.elapsedSeconds);
    }

    @Test
    public void buildRecordPair_supportsReasoningAndMixed() {
        AnswerRecordRecorder.RecordPair reasoning = AnswerRecordRecorder.buildRecordPair(
                AnswerOverviewRecord.TYPE_REASONING, "q1", "A", "A", true, 100L, 3);
        AnswerRecordRecorder.RecordPair mixed = AnswerRecordRecorder.buildRecordPair(
                AnswerOverviewRecord.TYPE_MIXED, "q2", "B", "C", false, 200L, 4);

        assertNotNull(reasoning);
        assertEquals(AnswerOverviewRecord.TYPE_REASONING, reasoning.detail.type);
        assertEquals(AnswerOverviewRecord.TYPE_REASONING, reasoning.overview.type);

        assertNotNull(mixed);
        assertEquals(AnswerOverviewRecord.TYPE_MIXED, mixed.detail.type);
        assertEquals(AnswerOverviewRecord.TYPE_MIXED, mixed.overview.type);
    }

    @Test
    public void buildRecordPair_returnsNullForUnsupportedOrNullType() {
        assertNull(AnswerRecordRecorder.buildRecordPair(null, "q", "1", "1", true, 100L, 1));
        assertNull(AnswerRecordRecorder.buildRecordPair("", "q", "1", "1", true, 100L, 1));
        assertNull(AnswerRecordRecorder.buildRecordPair("reading", "q", "1", "1", true, 100L, 1));
    }

    @Test
    public void buildRecordPair_normalizesNullFieldsAndNegativeElapsed() {
        AnswerRecordRecorder.RecordPair pair = AnswerRecordRecorder.buildRecordPair(
                AnswerOverviewRecord.TYPE_ARITHMETIC,
                null,
                null,
                null,
                false,
                500L,
                -5);

        assertNotNull(pair);
        assertEquals("", pair.detail.question);
        assertEquals("", pair.detail.userAnswer);
        assertEquals("", pair.detail.correctAnswer);
        assertEquals(0, pair.detail.elapsedSeconds);
        assertEquals(0, pair.overview.elapsedSeconds);
    }
}
