package com.book.mask.personalize;

/**
 * 某个 APP 的设置与当日状态快照，用于删除自定义 APP 后可撤销恢复。
 * <p>
 * 各字段为 null 表示删除前该项未被显式写入过，恢复时对其不作处理，
 * 避免把默认值固化成显式的每-APP 键。
 */
public class AppSettingsSnapshot {
    public Integer floatingTopOffset;
    public Integer floatingBottomOffset;
    public String hintSource;
    public String hintCustom;
    public Integer hintGeneration;
    public Boolean monitoringEnabled;
    public Integer showInterval;
    public String relaxedSelectedDate;
    public Integer relaxedCloseCount;
    public String lastRelaxedCloseDate;
    public String eightPmCapDate;
    public Integer eightPmCapLimit;
    public Long lastCloseTime;
    public Integer lastCloseInterval;
    public Boolean lastCloseResetRelaxed;
}
