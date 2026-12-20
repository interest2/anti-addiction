package com.book.mask.personalize;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * 单条防沉迷生效时段规则。
 *
 * <p>当 {@code endMinuteOfDay <= startMinuteOfDay} 时表示结束时间落在次日
 * （例如 22:30 - 次日 02:00；起止相同时如 00:00 - 次日 00:00 或 09:00 - 次日 09:00 表示连续 24 小时），
 * 归属于开始当天：若勾选周五，则周五 22:30 至周六 02:00（或周五 09:00 至周六 09:00）均生效。
 */
public class ScheduleRule {

    public static final int MINUTES_PER_DAY = 24 * 60;
    public static final int MIN_DURATION_MINUTES = 15;
    public static final int DEFAULT_START_MINUTE = 18 * 60;
    public static final int DEFAULT_END_MINUTE = 9 * 60;

    public static final int DAY_MONDAY = 1;
    public static final int DAY_TUESDAY = 1 << 1;
    public static final int DAY_WEDNESDAY = 1 << 2;
    public static final int DAY_THURSDAY = 1 << 3;
    public static final int DAY_FRIDAY = 1 << 4;
    public static final int DAY_SATURDAY = 1 << 5;
    public static final int DAY_SUNDAY = 1 << 6;

    public static final int DAYS_WORKDAYS =
            DAY_MONDAY | DAY_TUESDAY | DAY_WEDNESDAY | DAY_THURSDAY | DAY_FRIDAY;
    public static final int DAYS_MON_TO_SAT = DAYS_WORKDAYS | DAY_SATURDAY;
    public static final int DAYS_WEEKEND = DAY_SATURDAY | DAY_SUNDAY;
    public static final int DAYS_ALL = DAYS_WORKDAYS | DAYS_WEEKEND;

    private static final String[] DAY_LABELS = {
            "周一", "周二", "周三", "周四", "周五", "周六", "周日"
    };

    private String id;
    private int startMinuteOfDay;
    private int endMinuteOfDay;
    private int daysOfWeekMask;
    private boolean enabled;

    public ScheduleRule() {
        this(UUID.randomUUID().toString(), DEFAULT_START_MINUTE, DEFAULT_END_MINUTE, DAYS_MON_TO_SAT, true);
    }

    public ScheduleRule(String id,
                        int startMinuteOfDay,
                        int endMinuteOfDay,
                        int daysOfWeekMask,
                        boolean enabled) {
        this.id = (id == null || id.trim().isEmpty()) ? UUID.randomUUID().toString() : id;
        this.startMinuteOfDay = clampMinuteOfDay(startMinuteOfDay);
        this.endMinuteOfDay = clampMinuteOfDay(endMinuteOfDay);
        this.daysOfWeekMask = daysOfWeekMask & DAYS_ALL;
        this.enabled = enabled;
    }

    public ScheduleRule(ScheduleRule other) {
        this(
                other == null ? null : other.id,
                other == null ? DEFAULT_START_MINUTE : other.startMinuteOfDay,
                other == null ? DEFAULT_END_MINUTE : other.endMinuteOfDay,
                other == null ? DAYS_MON_TO_SAT : other.daysOfWeekMask,
                other == null || other.enabled
        );
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = (id == null || id.trim().isEmpty()) ? UUID.randomUUID().toString() : id;
    }

    public int getStartMinuteOfDay() {
        return startMinuteOfDay;
    }

    public void setStartMinuteOfDay(int startMinuteOfDay) {
        this.startMinuteOfDay = clampMinuteOfDay(startMinuteOfDay);
    }

    public int getEndMinuteOfDay() {
        return endMinuteOfDay;
    }

    public void setEndMinuteOfDay(int endMinuteOfDay) {
        this.endMinuteOfDay = clampMinuteOfDay(endMinuteOfDay);
    }

    public int getDaysOfWeekMask() {
        return daysOfWeekMask;
    }

    public void setDaysOfWeekMask(int daysOfWeekMask) {
        this.daysOfWeekMask = daysOfWeekMask & DAYS_ALL;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isCrossMidnight() {
        return endMinuteOfDay <= startMinuteOfDay;
    }

    public int getDurationMinutes() {
        if (endMinuteOfDay > startMinuteOfDay) {
            return endMinuteOfDay - startMinuteOfDay;
        }
        return (MINUTES_PER_DAY - startMinuteOfDay) + endMinuteOfDay;
    }

    public boolean hasAnyDaySelected() {
        return (daysOfWeekMask & DAYS_ALL) != 0;
    }

    public boolean isDaySelected(int dayIndex) {
        if (dayIndex < 0 || dayIndex > 6) {
            return false;
        }
        return (daysOfWeekMask & (1 << dayIndex)) != 0;
    }

    public boolean isValid() {
        return startMinuteOfDay >= 0
                && startMinuteOfDay < MINUTES_PER_DAY
                && endMinuteOfDay >= 0
                && endMinuteOfDay < MINUTES_PER_DAY
                && getDurationMinutes() >= MIN_DURATION_MINUTES
                && hasAnyDaySelected();
    }

    public String formatTimeRange() {
        String start = formatTime(startMinuteOfDay);
        String end = formatTime(endMinuteOfDay);
        if (isCrossMidnight()) {
            return start + " - 次日 " + end;
        }
        return start + " - " + end;
    }

    public String formatDaysSummary() {
        int mask = daysOfWeekMask & DAYS_ALL;
        if (mask == DAYS_ALL) {
            return "每天";
        }
        if (mask == DAYS_WORKDAYS) {
            return "工作日";
        }
        if (mask == DAYS_WEEKEND) {
            return "周末";
        }
        if (mask == 0) {
            return "未选日期";
        }
        // 连续 3 天及以上（如周一至周六）用简洁区间文案展示
        int first = -1;
        int last = -1;
        int count = 0;
        for (int i = 0; i < DAY_LABELS.length; i++) {
            if ((mask & (1 << i)) != 0) {
                if (first == -1) {
                    first = i;
                }
                last = i;
                count++;
            }
        }
        if (count >= 3 && (last - first + 1) == count) {
            return DAY_LABELS[first] + "至" + DAY_LABELS[last];
        }
        List<String> selected = new ArrayList<>();
        for (int i = 0; i < DAY_LABELS.length; i++) {
            if ((mask & (1 << i)) != 0) {
                selected.add(DAY_LABELS[i]);
            }
        }
        return String.join("、", selected);
    }

    public static String formatTime(int minuteOfDay) {
        int clamped = clampMinuteOfDay(minuteOfDay);
        return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60);
    }

    public static String getDayLabel(int dayIndex) {
        if (dayIndex < 0 || dayIndex >= DAY_LABELS.length) {
            return "";
        }
        return DAY_LABELS[dayIndex];
    }

    public static int dayIndexFromCalendar(int calendarDayOfWeek) {
        switch (calendarDayOfWeek) {
            case Calendar.MONDAY:
                return 0;
            case Calendar.TUESDAY:
                return 1;
            case Calendar.WEDNESDAY:
                return 2;
            case Calendar.THURSDAY:
                return 3;
            case Calendar.FRIDAY:
                return 4;
            case Calendar.SATURDAY:
                return 5;
            case Calendar.SUNDAY:
                return 6;
            default:
                return 0;
        }
    }

    private static int clampMinuteOfDay(int minuteOfDay) {
        if (minuteOfDay < 0) {
            return 0;
        }
        if (minuteOfDay >= MINUTES_PER_DAY) {
            return MINUTES_PER_DAY - 1;
        }
        return minuteOfDay;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ScheduleRule)) {
            return false;
        }
        ScheduleRule that = (ScheduleRule) o;
        return startMinuteOfDay == that.startMinuteOfDay
                && endMinuteOfDay == that.endMinuteOfDay
                && daysOfWeekMask == that.daysOfWeekMask
                && enabled == that.enabled
                && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, startMinuteOfDay, endMinuteOfDay, daysOfWeekMask, enabled);
    }
}
