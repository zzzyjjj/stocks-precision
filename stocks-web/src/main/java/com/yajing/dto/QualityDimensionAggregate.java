package com.yajing.dto;

import lombok.Data;

@Data
public class QualityDimensionAggregate {
    private String dimension;
    private Long evaluated;
    private Long passed;
}
