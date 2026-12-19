package com.book.mask.personalize;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 时段模式配置快照：用于已生效配置与页面草稿对比、备份导出导入。
 */
public class ScheduleConfig {

    private final boolean scheduleModeEnabled;
    private final List<ScheduleRule> rules;

    public ScheduleConfig(boolean scheduleModeEnabled, List<ScheduleRule> rules) {
        this.scheduleModeEnabled = scheduleModeEnabled;
        List<ScheduleRule> copy = new ArrayList<>();
        if (rules != null) {
            for (ScheduleRule rule : rules) {
                if (rule != null) {
                    copy.add(new ScheduleRule(rule));
                }
            }
        }
        this.rules = copy;
    }

    public boolean isScheduleModeEnabled() {
        return scheduleModeEnabled;
    }

    public List<ScheduleRule> getRules() {
        List<ScheduleRule> copy = new ArrayList<>(rules.size());
        for (ScheduleRule rule : rules) {
            copy.add(new ScheduleRule(rule));
        }
        return Collections.unmodifiableList(copy);
    }

    public int getEnabledValidRuleCount() {
        int count = 0;
        for (ScheduleRule rule : rules) {
            if (rule.isEnabled() && rule.isValid()) {
                count++;
            }
        }
        return count;
    }

    /**
     * 是否存在实际生效的指定时段管控（开启了「指定时段」且至少有 1 条有效已开启规则）。
     * 所有规则均关闭时等同于默认的全天管控。
     */
    public boolean hasEffectiveSchedule() {
        return scheduleModeEnabled && getEnabledValidRuleCount() > 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ScheduleConfig)) {
            return false;
        }
        ScheduleConfig that = (ScheduleConfig) o;
        return scheduleModeEnabled == that.scheduleModeEnabled
                && Objects.equals(rules, that.rules);
    }

    @Override
    public int hashCode() {
        return Objects.hash(scheduleModeEnabled, rules);
    }
}
