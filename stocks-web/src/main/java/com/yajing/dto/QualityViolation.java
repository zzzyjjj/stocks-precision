package com.yajing.dto;

import java.time.LocalDateTime;

/**
 * 质量差错明细，用于定位到文章 + 规则 + 字段。
 */
public record QualityViolation(
        String articleId,
        String ruleCode,
        String dimension,
        String severity,
        String fieldName,
        String message,
        LocalDateTime evaluatedAt
) {
}
