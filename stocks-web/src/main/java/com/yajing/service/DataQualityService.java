package com.yajing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yajing.dto.DimensionMetrics;
import com.yajing.dto.QualityDimensionAggregate;
import com.yajing.dto.QualityReport;
import com.yajing.dto.QualityViolation;
import com.yajing.entity.DataQualityResult;
import com.yajing.mapper.DataQualityResultMapper;
import com.yajing.news.quality.QualityDimension;
import com.yajing.news.quality.QualityRuleResult;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 质量结果写入与报告聚合。报告的时间参数统一使用 UTC，避免“按北京时间查 GMT 字段”的错位。
 */
@Service
public class DataQualityService {

    @Resource
    private DataQualityResultMapper dataQualityResultMapper;

    /**
     * 同一篇文章重复执行规则时先删后插，避免累计出重复结果。
     */
    public void replaceResults(String articleId, List<QualityRuleResult> results, LocalDateTime evaluatedAt) {
        dataQualityResultMapper.delete(new LambdaQueryWrapper<DataQualityResult>()
                .eq(DataQualityResult::getArticleId, articleId));
        for (QualityRuleResult result : results) {
            DataQualityResult entity = new DataQualityResult();
            entity.setArticleId(articleId);
            entity.setRuleCode(result.ruleCode());
            entity.setDimension(result.dimension());
            entity.setSeverity(result.severity().name());
            entity.setPassed(result.passed());
            entity.setFieldName(result.fieldName());
            entity.setMessage(result.message());
            entity.setEvaluatedAt(evaluatedAt);
            dataQualityResultMapper.insert(entity);
        }
    }

    public QualityReport report(Instant from, Instant to) {
        LocalDateTime dbFrom = LocalDateTime.ofInstant(from, ZoneOffset.UTC);
        LocalDateTime dbTo = LocalDateTime.ofInstant(to, ZoneOffset.UTC);
        long evaluatedArticles = dataQualityResultMapper.countEvaluatedArticles(dbFrom, dbTo);
        List<QualityDimensionAggregate> aggregates = dataQualityResultMapper.aggregateByDimension(dbFrom, dbTo);

        Map<String, DimensionMetrics> dimensions = new LinkedHashMap<>();
        for (QualityDimension dimension : QualityDimension.values()) {
            dimensions.put(dimension.name(), new DimensionMetrics(0, 0, 0));
        }
        long evaluated = 0;
        long passed = 0;
        for (QualityDimensionAggregate aggregate : aggregates) {
            long total = aggregate.getEvaluated() == null ? 0 : aggregate.getEvaluated();
            long pass = aggregate.getPassed() == null ? 0 : aggregate.getPassed();
            evaluated += total;
            passed += pass;
            dimensions.put(aggregate.getDimension(), new DimensionMetrics(total, pass, percent(pass, total)));
        }
        return new QualityReport(from, to, evaluatedArticles, evaluated, passed,
                percent(passed, evaluated), dimensions);
    }

    public List<QualityViolation> violations(Instant from, Instant to, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return dataQualityResultMapper.recentViolations(
                        LocalDateTime.ofInstant(from, ZoneOffset.UTC),
                        LocalDateTime.ofInstant(to, ZoneOffset.UTC),
                        safeLimit)
                .stream()
                .map(r -> new QualityViolation(r.getArticleId(), r.getRuleCode(), r.getDimension(),
                        r.getSeverity(), r.getFieldName(), r.getMessage(), r.getEvaluatedAt()))
                .collect(Collectors.toList());
    }

    public List<QualityViolation> violationsByArticle(String articleId) {
        return dataQualityResultMapper.selectList(new LambdaQueryWrapper<DataQualityResult>()
                        .eq(DataQualityResult::getArticleId, articleId)
                        .eq(DataQualityResult::getPassed, false)
                        .orderByAsc(DataQualityResult::getId))
                .stream()
                .map(r -> new QualityViolation(r.getArticleId(), r.getRuleCode(), r.getDimension(),
                        r.getSeverity(), r.getFieldName(), r.getMessage(), r.getEvaluatedAt()))
                .collect(Collectors.toList());
    }

    private double percent(long passed, long total) {
        if (total <= 0) {
            return 0.0;
        }
        return Math.round(passed * 10000.0 / total) / 100.0;
    }
}
