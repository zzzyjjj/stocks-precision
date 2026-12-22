package com.yajing.news.controller;

import com.yajing.dto.ApiResult;
import com.yajing.entity.EsReconcileRecord;
import com.yajing.news.quality.QualityAuditService;
import com.yajing.news.search.NewsIndexService;
import com.yajing.news.service.NewsReconcileService;
import jakarta.annotation.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运维接口：ES 索引回填/别名切换、历史质量重算。
 * 若配置了 news.pipeline.admin.token，则请求头 X-Admin-Token 必须匹配。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    @Resource
    private NewsIndexService newsIndexService;

    @Resource
    private QualityAuditService qualityAuditService;

    @Resource
    private NewsReconcileService newsReconcileService;

    @PostMapping("/search/reindex")
    public ApiResult<Map<String, Object>> reindex(
            @RequestParam(required = false) String targetIndex) throws IOException {
        NewsIndexService.ReindexResult result = newsIndexService.reindexAll(targetIndex);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("indexed", result.indexed());
        data.put("targetIndex", result.targetIndex());
        return ApiResult.success(data);
    }

    @PostMapping("/quality/reaudit")
    public ApiResult<Map<String, Object>> reaudit(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "1000") int limit) {
        int count = qualityAuditService.reaudit(from, to, limit);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("audited", count);
        data.put("limit", limit);
        return ApiResult.success(data);
    }

    @PostMapping("/reconcile/run")
    public ApiResult<EsReconcileRecord> reconcile() throws Exception {
        return ApiResult.success(newsReconcileService.runReconcile());
    }
}
