package com.book.mask.personalize;

import android.os.SystemClock;
import android.util.Log;

/**
 * 统一的答题记录写入工具：同时写入详情库（{@link ChallengeRecordStore}）与概况库（{@link AnswerOverviewStore}），
 * 并保证二者 {@code timestamp} 与概要字段严格一致。
 */
public final class AnswerRecordRecorder {

    private static final String TAG = "AnswerRecordRecorder";

    private AnswerRecordRecorder() {
    }

    /** 详情与概况成对记录（纯 Java，便于单元测试）。 */
    public static final class RecordPair {
        public final ChallengeRecord detail;
        public final AnswerOverviewRecord overview;

        public RecordPair(ChallengeRecord detail, AnswerOverviewRecord overview) {
            this.detail = detail;
            this.overview = overview;
        }
    }

    /** 落地一条算术题答题记录。 */
    public static void recordArithmetic(
            String question,
            String userAnswer,
            String correctAnswer,
            boolean passed,
            long startElapsedMs) {
        record(
                AnswerOverviewRecord.TYPE_ARITHMETIC,
                question,
                userAnswer,
                correctAnswer,
                passed,
                startElapsedMs);
    }

    /** 落地一条指定题型的答题记录；存储异常仅记录日志，不阻断正常验证流程。 */
    public static void record(
            String recordType,
            String question,
            String userAnswer,
            String correctAnswer,
            boolean passed,
            long startElapsedMs) {
        try {
            int elapsedSeconds = computeElapsedSeconds(startElapsedMs, SystemClock.elapsedRealtime());
            long now = System.currentTimeMillis();
            RecordPair pair = buildRecordPair(
                    recordType,
                    question,
                    userAnswer,
                    correctAnswer,
                    passed,
                    now,
                    elapsedSeconds);
            if (pair == null) {
                return;
            }
            new ChallengeRecordStore().addRecord(pair.detail);
            new AnswerOverviewStore().addRecord(pair.overview);
            Log.d(TAG, "已保存答题记录, type=" + recordType + ", 答对=" + passed + ", 耗时=" + elapsedSeconds);
        } catch (Exception e) {
            Log.e(TAG, "保存答题记录失败", e);
        }
    }

    /**
     * 计算单题耗时（秒）。
     *
     * <p>{@code startElapsedMs <= 0} 返回 0（表示未计时）；已计时但不足 1 秒时记为 1 秒，
     * 避免界面显示成未计时的 "-"。
     */
    public static int computeElapsedSeconds(long startElapsedMs, long nowElapsedMs) {
        if (startElapsedMs <= 0L) {
            return 0;
        }
        long diffSeconds = Math.max(0L, (nowElapsedMs - startElapsedMs) / 1000L);
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1L, diffSeconds));
    }

    /** 构造一致的详情与概况记录对；不支持的题型返回 {@code null}。 */
    public static RecordPair buildRecordPair(
            String recordType,
            String question,
            String userAnswer,
            String correctAnswer,
            boolean passed,
            long timestamp,
            int elapsedSeconds) {
        if (!AnswerOverviewRecord.isSupportedType(recordType)) {
            return null;
        }
        int safeElapsed = Math.max(0, elapsedSeconds);

        ChallengeRecord detail = new ChallengeRecord();
        detail.type = recordType;
        detail.timestamp = timestamp;
        detail.question = question == null ? "" : question;
        detail.userAnswer = userAnswer == null ? "" : userAnswer;
        detail.correctAnswer = correctAnswer == null ? "" : correctAnswer;
        detail.passed = passed;
        detail.elapsedSeconds = safeElapsed;

        AnswerOverviewRecord overview = new AnswerOverviewRecord();
        overview.type = recordType;
        overview.timestamp = timestamp;
        overview.elapsedSeconds = safeElapsed;
        overview.passed = passed;

        return new RecordPair(detail, overview);
    }
}
