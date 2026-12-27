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
 * <p>{@code startMinuteOfDay} 取值范围为 {@code [0, 1439]}（00:00 ~ 23:59），
 * {@code endMinuteOfDay} 取值范围为 {@code [1, 1440]}（00:01 ~ 24:00；历史值 {@code 0} 自动归一为 {@code 1440}）。
 * 当日全天表示为 {@code 00:00 - 24:00}（不跨次日）；
 * 当 {@code endMinuteOfDay <= startMinuteOfDay} 时表示结束时间落在次日
 * （例如 22:30 - 次日 02:00；非零点起止相同时如 09:00 - 次日 09:00 表示跨日连续 24 小时），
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
        this.startMinuteOfDay = clampStartMinuteOfDay(startMinuteOfDay);
        this.endMinuteOfDay = clampEndMinuteOfDay(endMinuteOfDay);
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
        this.startMinuteOfDay = clampStartMinuteOfDay(startMinuteOfDay);
    }

    public int getEndMinuteOfDay() {
        return endMinuteOfDay;
    }

    public void setEndMinuteOfDay(int endMinuteOfDay) {
        this.endMinuteOfDay = clampEndMinuteOfDay(endMinuteOfDay);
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
                && endMinuteOfDay > 0
                && endMinuteOfDay <= MINUTES_PER_DAY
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
        if (mask == DAYS_WEEKEND) {
            return "周末";
        }
        if (mask == 0) {
            return "未选日期";
        }
        List<String> parts = new ArrayList<>();
        int i = 0;
        while (i < DAY_LABELS.length) {
            if ((mask & (1 << i)) == 0) {
                i++;
                continue;
            }
            int start = i;
            while (i + 1 < DAY_LABELS.length && (mask & (1 << (i + 1))) != 0) {
                i++;
            }
            int end = i;
            int len = end - start + 1;
            if (start == 5 && end == 6) {
                parts.add("周末");
            } else if (len >= 3) {
                parts.add(DAY_LABELS[start] + "至" + DAY_LABELS[end]);
            } else {
                for (int d = start; d <= end; d++) {
                    parts.add(DAY_LABELS[d]);
                }
            }
            i++;
        }
        return String.join("、", parts);
    }

    public static String formatTime(int minuteOfDay) {
        int clamped = Math.max(0, Math.min(MINUTES_PER_DAY, minuteOfDay));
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

    private static int clampStartMinuteOfDay(int minuteOfDay) {
        if (minuteOfDay < 0) {
            return 0;
        }
        if (minuteOfDay >= MINUTES_PER_DAY) {
            return MINUTES_PER_DAY - 1;
        }
        return minuteOfDay;
    }

    private static int clampEndMinuteOfDay(int minuteOfDay) {
        if (minuteOfDay == 0) {
            return MINUTES_PER_DAY;
        }
        if (minuteOfDay < 0) {
            return 1;
        }
        if (minuteOfDay > MINUTES_PER_DAY) {
            return MINUTES_PER_DAY;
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
