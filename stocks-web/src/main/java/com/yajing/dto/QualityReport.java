package com.yajing.dto;

import java.time.Instant;
import java.util.Map;

/**
 * 数据质量报告。各维度与整体通过率均以百分比表示，保留两位小数。
 */
public record QualityReport(
        Instant from,
        Instant to,
        long evaluatedArticles,
        long evaluatedRules,
        long passedRules,
        double passRate,
        Map<String, DimensionMetrics> dimensions
) {
}
