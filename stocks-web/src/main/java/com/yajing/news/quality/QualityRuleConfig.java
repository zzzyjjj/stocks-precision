package com.yajing.news.quality;

import lombok.Data;

import java.util.List;

/**
 * 一条配置化质量规则。具体类型由 type 决定，不引入 Drools：
 * 读取 YAML -> 执行规则 -> 记录每条规则结果，便于解释和扩展。
 */
@Data
public class QualityRuleConfig {

    private String code;
    private String name;
    private String type;
    private String dimension;
    private String severity = "ERROR";
    private String field;
    private String otherField;
    private String pattern;
    private List<String> values;
    private Integer maxLength;
    private Integer toleranceMinutes = 15;
    private Integer offsetHours = 8;
    private Integer maxHammingDistance = 3;
    private Integer candidateDays = 7;
    private Integer maxHours = 24;
    private String message;
    private boolean enabled = true;
}
