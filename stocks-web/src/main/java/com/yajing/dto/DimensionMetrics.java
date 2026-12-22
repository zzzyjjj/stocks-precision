package com.yajing.dto;

/**
 * 某一质量维度的通过率 = passed / evaluated。
 */
public record DimensionMetrics(long evaluated, long passed, double passRate) {
}
