package com.yajing.news.quality;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.yajing.news.config.NewsProperties;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 启动时加载并校验 quality-rules.yml。配置错误直接 fail-fast，避免带病上线。
 */
@Component
public class QualityRuleRegistry {

    private static final Set<String> SUPPORTED_TYPES = Set.of(
            "REQUIRED", "MAX_LENGTH", "REGEX", "URL", "ENUM", "NOT_FUTURE",
            "TIME_OFFSET", "DEDUP_URL", "DEDUP_SIMHASH", "MAX_LATENCY"
    );

    private final List<QualityRuleConfig> rules;

    public QualityRuleRegistry(NewsProperties properties, ResourceLoader resourceLoader) {
        String location = properties.getQuality().getRulesFile();
        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException("数据质量规则文件不存在: " + location);
        }
        ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
        try (InputStream input = resource.getInputStream()) {
            QualityRuleSet ruleSet = mapper.readValue(input, QualityRuleSet.class);
            if (ruleSet == null || ruleSet.getRules() == null || ruleSet.getRules().isEmpty()) {
                throw new IllegalStateException("数据质量规则文件为空: " + location);
            }
            this.rules = List.copyOf(ruleSet.getRules());
        } catch (IOException e) {
            throw new IllegalStateException("读取数据质量规则失败: " + location, e);
        }
        validate();
    }

    public List<QualityRuleConfig> getRules() {
        return rules;
    }

    private void validate() {
        Set<String> codes = new HashSet<>();
        for (QualityRuleConfig rule : rules) {
            if (StringUtils.isBlank(rule.getCode())) {
                throw new IllegalStateException("规则 code 不能为空");
            }
            if (!codes.add(rule.getCode())) {
                throw new IllegalStateException("规则 code 重复: " + rule.getCode());
            }
            rule.setType(rule.getType() == null ? null : rule.getType().toUpperCase(Locale.ROOT));
            rule.setDimension(rule.getDimension() == null ? null : rule.getDimension().toUpperCase(Locale.ROOT));
            rule.setSeverity(rule.getSeverity() == null ? "ERROR" : rule.getSeverity().toUpperCase(Locale.ROOT));
            if (rule.getType() == null || !SUPPORTED_TYPES.contains(rule.getType())) {
                throw new IllegalStateException("不支持的规则类型: " + rule.getType() + " (" + rule.getCode() + ")");
            }
            try {
                QualityDimension.valueOf(rule.getDimension());
            } catch (Exception e) {
                throw new IllegalStateException("非法质量维度: " + rule.getDimension() + " (" + rule.getCode() + ")");
            }
            try {
                RuleSeverity.valueOf(rule.getSeverity());
            } catch (Exception e) {
                throw new IllegalStateException("非法严重级别: " + rule.getSeverity() + " (" + rule.getCode() + ")");
            }
            if (StringUtils.isBlank(rule.getField()) && !"TIME_OFFSET".equals(rule.getType())) {
                throw new IllegalStateException("规则缺少 field: " + rule.getCode());
            }
            switch (rule.getType()) {
                case "REGEX" -> require(!StringUtils.isBlank(rule.getPattern()), "REGEX 规则缺少 pattern: " + rule.getCode());
                case "ENUM" -> require(rule.getValues() != null && !rule.getValues().isEmpty(),
                        "ENUM 规则缺少 values: " + rule.getCode());
                case "MAX_LENGTH" -> require(rule.getMaxLength() != null && rule.getMaxLength() > 0,
                        "MAX_LENGTH 规则缺少 maxLength: " + rule.getCode());
                case "TIME_OFFSET", "MAX_LATENCY" -> require(StringUtils.isNotBlank(rule.getOtherField()),
                        rule.getType() + " 规则缺少 otherField: " + rule.getCode());
                default -> {
                }
            }
        }
    }

    private void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
