package com.yajing.news.quality;

/**
 * 单条规则的执行结果。message 只在失败时填充，方便差错明细定位字段。
 */
public record QualityRuleResult(
        String ruleCode,
        String dimension,
        RuleSeverity severity,
        boolean passed,
        String fieldName,
        String message
) {
}
