package com.book.mask.personalize;

/**
 * 答题「概况」单条记录：仅保留列表所需的概要字段，供「答题记录」概况展示。
 * 与 {@link ChallengeRecord}（详情）分开保存，概况保留量更大（详见
 * {@link com.book.mask.constant.QuestionConst} 中 CHALLENGE_OVERVIEW_MAX / CHALLENGE_RECORD_MAX）。
 */
public final class AnswerOverviewRecord {

    public static final String TYPE_ARITHMETIC = "arithmetic";
    /** 旧版本把推理、混合都写为 challenge；读取时按推理题兼容。 */
    public static final String TYPE_CHALLENGE = "challenge";
    public static final String TYPE_REASONING = "reasoning";
    public static final String TYPE_MIXED = "mixed";

    /** 题型：算术 / 推理 / 混合；历史版本写入的已下线题型（阅读 / 听力 / 复述 / 听述）记录不再展示，并在下次写入时被丢弃。 */
    public String type = "";
    /** 答题完成时间（毫秒时间戳），与对应详情记录保持一致 */
    public long timestamp;
    /** 答题耗时（秒） */
    public int elapsedSeconds;
    /** 是否通过 */
    public boolean passed;

    public AnswerOverviewRecord() {
    }

    /** 当前仍支持展示的题型（含旧版本的 challenge）。 */
    public static boolean isSupportedType(String type) {
        return TYPE_ARITHMETIC.equals(type)
                || TYPE_CHALLENGE.equals(type)
                || TYPE_REASONING.equals(type)
                || TYPE_MIXED.equals(type);
    }
}
