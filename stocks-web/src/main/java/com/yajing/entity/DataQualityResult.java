package com.yajing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 一次规则执行的结果明细，作为质量报告和差错排查的事实表。
 */
@Data
@TableName("data_quality_result")
public class DataQualityResult {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String articleId;
    private String ruleCode;
    private String dimension;
    private String severity;
    private Boolean passed;
    private String fieldName;
    private String message;
    private LocalDateTime evaluatedAt;

}
