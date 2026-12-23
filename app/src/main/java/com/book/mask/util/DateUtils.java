package com.book.mask.util;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Log;

import com.book.mask.constant.Const;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class DateUtils {

    private static final String TAG = "DateUtils";

    /** 每日免答题次数与各卡片宽松次数的重置时刻（凌晨 3 点）。 */
    public static final int DAILY_QUOTA_RESET_HOUR = 3;
    /** 晚间宽松额度收敛起始时刻（20 点，持续至次日 {@link #DAILY_QUOTA_RESET_HOUR} 点前）。 */
    public static final int EVENING_QUOTA_CAP_START_HOUR = 20;

    private static final int GOAL_TEXT_MAX_LENGTH = 6;                        // 目标内容最多展示 6 个字，超出用…省略

    /**
     * 格式化时间戳为可读格式
     */
    public static String formatTime(long timestamp) {
        if (timestamp == 0) return "未设置";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                .format(new Date(timestamp));
    }

    /**
     * 格式化时间戳为 24 小时制 HH:mm（如 18:05）。
     */
    public static String formatHourMinute(long timestamp) {
        if (timestamp <= 0L) {
            return "";
        }
        return new SimpleDateFormat("HH:mm", Locale.getDefault())
                .format(new Date(timestamp));
    }

    /**
     * 格式化剩余时间为MM:SS格式
     */
    public static String formatRemainingTime(long remainingMillis) {
        if (remainingMillis <= 0) {
            return "00:00";
        }

        int totalSeconds = (int) (remainingMillis / 1000);
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;

        return String.format("%02d:%02d", minutes, seconds);
    }

    /** 答题记录用完整耗时格式：MM:SS，秒补零。 */
    public static String formatChallengeDurationFull(long elapsedSeconds) {
        long minutes = elapsedSeconds / 60;
        long seconds = elapsedSeconds % 60;
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }


    /**
     * 获取当前自然日日期字符串 "yyyy-MM-dd"（按 00:00 切换）。
     */
    public static String getCurrentDate() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(new java.util.Date());
    }

    /**
     * 获取当前额度日日期字符串 "yyyy-MM-dd"（按凌晨 {@link #DAILY_QUOTA_RESET_HOUR}:00 切换）。
     */
    public static String getQuotaDate() {
        return getQuotaDate(System.currentTimeMillis());
    }

    /**
     * 获取指定时间戳所属的额度日日期字符串 "yyyy-MM-dd"（{@code [当日 03:00, 次日 03:00)} 归属当日）。
     */
    public static String getQuotaDate(long timeMillis) {
        Calendar quotaStart = getQuotaDayStartCalendar(timeMillis);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                .format(quotaStart.getTime());
    }

    /**
     * 返回指定时间戳所属额度周期的起点 {@link Calendar}（当日或前一日的 {@code 03:00:00.000}）。
     */
    public static Calendar getQuotaDayStartCalendar(long timeMillis) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(timeMillis);
        if (calendar.get(Calendar.HOUR_OF_DAY) < DAILY_QUOTA_RESET_HOUR) {
            calendar.add(Calendar.DAY_OF_YEAR, -1);
        }
        calendar.set(Calendar.HOUR_OF_DAY, DAILY_QUOTA_RESET_HOUR);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar;
    }

    /**
     * 判断指定时间戳是否处于当前额度周期的晚间宽松额度收敛窗口 {@code [20:00, 次日 03:00)}。
     */
    public static boolean isInEveningQuotaCapWindow(long timeMillis) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(timeMillis);
        int hour = calendar.get(Calendar.HOUR_OF_DAY);
        return hour >= EVENING_QUOTA_CAP_START_HOUR || hour < DAILY_QUOTA_RESET_HOUR;
    }

    /** 下次进入晚间宽松额度限制或重置每日额度的时刻。 */
    public static long getNextQuotaChangeMillis(long timeMillis) {
        Calendar next = getQuotaDayStartCalendar(timeMillis);
        if (isInEveningQuotaCapWindow(timeMillis)) {
            next.add(Calendar.DAY_OF_YEAR, 1);
        } else {
            next.set(Calendar.HOUR_OF_DAY, EVENING_QUOTA_CAP_START_HOUR);
        }
        return next.getTimeInMillis();
    }

    /**
     * 纳秒转毫秒（double，保留小数用于耗时诊断）
     */
    public static double nanosToMillis(long nanos) {
        return nanos / 1_000_000.0;
    }

    /**
     * 格式化毫秒耗时为三位小数字符串，用于诊断日志
     */
    public static String formatMillis(double millis) {
        return String.format(Locale.getDefault(), "%.3f", millis);
    }

    /**
     * 悬浮窗独立目标倒计时文案分段结构（纯 Java，便于单元测试）。
     */
    public static final class FloatingGoalParts {
        public final String prefix;
        public final String dayNumber;
        public final String suffix;
        public final boolean urgent;

        public FloatingGoalParts(String prefix, String dayNumber, String suffix, boolean urgent) {
            this.prefix = prefix;
            this.dayNumber = dayNumber;
            this.suffix = suffix;
            this.urgent = urgent;
        }

        public String fullText() {
            return dayNumber == null ? prefix : prefix + dayNumber + suffix;
        }
    }

    /**
     * 按剩余天数与目标名计算悬浮窗目标倒计时文案及紧急标记（无 Android UI 依赖）。
     */
    public static FloatingGoalParts resolveFloatingGoalParts(Integer daysRemaining, String motivationTag) {
        return resolveFloatingGoalParts(daysRemaining, motivationTag, GOAL_TEXT_MAX_LENGTH);
    }

    /**
     * 同上，但目标内容最多展示 {@code maxGoalLength} 个字，超出用…省略。
     */
    public static FloatingGoalParts resolveFloatingGoalParts(
            Integer daysRemaining, String motivationTag, int maxGoalLength) {
        if (daysRemaining == null) {
            return null;
        }
        String goalText = formatGoalText(motivationTag, maxGoalLength);
        if (daysRemaining > 0) {
            return new FloatingGoalParts(
                    "距离「" + goalText + "」还有 ",
                    String.valueOf(daysRemaining),
                    " 天",
                    daysRemaining < 10);
        }
        if (daysRemaining == 0) {
            return new FloatingGoalParts("今天是" + goalText + "的完成日期", null, "", true);
        }
        return new FloatingGoalParts(
                goalText + "已过期 ",
                String.valueOf(Math.abs(daysRemaining)),
                " 天",
                true);
    }

    /**
     * 生成悬浮窗独立目标倒计时文字（仅高亮天数数字或到期当日文案，其余文字继承控件主题色）。
     */
    public static CharSequence buildFloatingGoalHint(
            String targetDateStr, String motivationTag, int normalDaysColor, int urgentDaysColor) {
        return buildFloatingGoalHint(targetDateStr, motivationTag, normalDaysColor, urgentDaysColor,
                null, 0);
    }

    /**
     * 按控件实际可用宽度展示目标内容：整行放得下就完整展示，放不下时才截断并用…省略。
     *
     * @param paint      用于测量文案宽度的画笔（通常取 TextView.getPaint()），为 null 时退回固定字数上限
     * @param maxWidthPx 单行可用宽度（像素），小于等于 0 时退回固定字数上限
     */
    public static CharSequence buildFloatingGoalHint(
            String targetDateStr, String motivationTag, int normalDaysColor, int urgentDaysColor,
            Paint paint, int maxWidthPx) {
        Integer daysRemaining = getDaysRemaining(targetDateStr);
        FloatingGoalParts parts;
        if (paint == null || maxWidthPx <= 0 || motivationTag == null) {
            parts = resolveFloatingGoalParts(daysRemaining, motivationTag);
        } else {
            parts = null;
            for (int len = motivationTag.length(); len >= 1; len--) {
                parts = resolveFloatingGoalParts(daysRemaining, motivationTag, len);
                if (parts == null || paint.measureText(parts.fullText()) <= maxWidthPx) {
                    break;
                }
            }
        }
        if (parts == null) {
            return "";
        }

        String full = parts.fullText();
        SpannableString spannable = new SpannableString(full);
        int highlightColor = parts.urgent ? urgentDaysColor : normalDaysColor;
        if (parts.dayNumber != null) {
            int dayStart = parts.prefix.length();
            int dayEnd = dayStart + parts.dayNumber.length();
            spannable.setSpan(new ForegroundColorSpan(highlightColor), dayStart, dayEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            spannable.setSpan(new StyleSpan(Typeface.BOLD), dayStart, dayEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else {
            spannable.setSpan(new ForegroundColorSpan(highlightColor), 0, full.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            spannable.setSpan(new StyleSpan(Typeface.BOLD), 0, full.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        Log.d(TAG, "日期提示: " + full);
        return spannable;
    }

    /** 目标内容展示：未设置时回落为“目标”；超过 6 字保留前 6 字并用…省略。 */
    private static String formatGoalText(String motivationTag, int maxLength) {
        if (motivationTag == null || motivationTag.isEmpty() || Const.TARGET_TO_BE_SET.equals(motivationTag)) {
            return "目标";
        }
        return motivationTag.length() > maxLength
                ? motivationTag.substring(0, maxLength) + "…"
                : motivationTag;
    }

    public static String countdownDate(String targetDateStr) {
        Integer daysRemaining = getDaysRemaining(targetDateStr);
        if (daysRemaining == null) {
            return "";
        }
        if (daysRemaining > 0) {
            return "还剩 " + daysRemaining + " 天";
        }
        if (daysRemaining == 0) {
            return "今天到期";
        }
        return "已过期 " + Math.abs(daysRemaining) + " 天";
    }

    public static Integer getDaysRemaining(String targetDateStr) {
        if (targetDateStr == null
                || targetDateStr.isEmpty()
                || Const.TARGET_TO_BE_SET.equals(targetDateStr)) {
            return null;
        }

        try {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
            Date targetDate = sdf.parse(targetDateStr);
            if (targetDate == null) {
                return null;
            }

            Calendar today = Calendar.getInstance();
            today.set(Calendar.HOUR_OF_DAY, 0);
            today.set(Calendar.MINUTE, 0);
            today.set(Calendar.SECOND, 0);
            today.set(Calendar.MILLISECOND, 0);

            Calendar targetCalendar = Calendar.getInstance();
            targetCalendar.setTime(targetDate);
            targetCalendar.set(Calendar.HOUR_OF_DAY, 0);
            targetCalendar.set(Calendar.MINUTE, 0);
            targetCalendar.set(Calendar.SECOND, 0);
            targetCalendar.set(Calendar.MILLISECOND, 0);

            long timeDiff = targetCalendar.getTimeInMillis() - today.getTimeInMillis();
            return (int) Math.round(timeDiff / (24.0 * 60 * 60 * 1000));
        } catch (Exception e) {
            Log.e(TAG, "计算剩余天数失败", e);
            return null;
        }
    }

}
