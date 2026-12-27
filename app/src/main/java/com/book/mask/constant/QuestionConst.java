package com.book.mask.constant;

public final class QuestionConst {

    private QuestionConst() {
    }

    // 算术题-悬浮窗：默认数字位数
    public static final int ADD_LEN_DEFAULT = 5;
    public static final int SUB_LEN_DEFAULT = 5;
    public static final int MUL_FIRST_LEN_DEFAULT = 2;
    public static final int MUL_SECOND_LEN_DEFAULT = 2;
    // 混合题型比例默认值：推理题 20%，其余 80% 为本地算术题
    public static final double MIXED_REASONING_QUIZ_RATIO_DEFAULT = 0.2D;
    // 算术题-设置：自定义难度 位数范围
    public static final int ADD_LEN_MIN = 4;
    public static final int ADD_LEN_MAX = 7;
    public static final int MUL_LEN_MIN = 2;
    public static final int MUL_LEN_MAX = 4;
    // 算术题-卡片难度
    public static final int ADD_LEN_CARD = 7;
    public static final int SUB_LEN_CARD = 7;
    public static final int MUL_FIRST_CARD = 4;
    public static final int MUL_SECOND_CARD = 4;
    // 算术题-指定时段难度
    public static final int ADD_LEN_SCHEDULE = 6;
    public static final int SUB_LEN_SCHEDULE = 6;
    public static final int MUL_FIRST_SCHEDULE = 3;
    public static final int MUL_SECOND_SCHEDULE = 3;
    // 答题记录：各题型（算术 / 推理 / 混合）「详情」各自最多保留的记录条数，新的在前，超过上限丢弃最旧
    public static final int CHALLENGE_RECORD_MAX = 2;
    // 答题记录：各题型「概况」各自最多保留的记录条数，为详情量的 10 倍（仅存概要字段，内存占用低）
    public static final int CHALLENGE_OVERVIEW_MAX = CHALLENGE_RECORD_MAX * 10;
}
