package com.yajing.news.quality;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class QualityRuleSet {
    private List<QualityRuleConfig> rules = new ArrayList<>();
}
