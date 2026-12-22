package com.yajing.news.controller;

import com.yajing.dto.QualityReport;
import com.yajing.dto.QualityViolation;
import com.yajing.entity.EsReconcileRecord;
import com.yajing.service.DataQualityService;
import com.yajing.news.service.NewsReconcileService;
import jakarta.annotation.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 质量报告与差错明细。时间参数是 ISO-8601 UTC，例如 2026-12-22T00:00:00Z。
 */
@RestController
@RequestMapping("/api/quality")
public class QualityController {

    @Resource
    private DataQualityService dataQualityService;

    @Resource
    private NewsReconcileService qualityReconcileService;

    @GetMapping("/report")
    public QualityReport report(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        Instant end = to == null ? Instant.now() : to;
        Instant start = from == null ? end.minus(Duration.ofDays(7)) : from;
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("from 不能晚于 to");
        }
        return dataQualityService.report(start, end);
    }

    @GetMapping("/violations")
    public List<QualityViolation> violations(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "50") int limit) {
        Instant end = to == null ? Instant.now() : to;
        Instant start = from == null ? end.minus(Duration.ofDays(7)) : from;
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("from 不能晚于 to");
        }
        return dataQualityService.violations(start, end, limit);
    }

    @GetMapping("/articles/{articleId}/violations")
    public List<QualityViolation> violationsByArticle(@PathVariable String articleId) {
        return dataQualityService.violationsByArticle(articleId);
    }

    @GetMapping("/reconcile/latest")
    public EsReconcileRecord latestReconcile() {
        EsReconcileRecord latest = qualityReconcileService.latest();
        if (latest == null) {
            throw new IllegalArgumentException("尚未执行过对账任务");
        }
        return latest;
    }
}
