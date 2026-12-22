package com.yajing.news.quality;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.yajing.entity.USStockRss;
import com.yajing.mapper.USStockRssMapper;
import com.yajing.news.config.NewsProperties;
import com.yajing.service.DataQualityService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 对历史数据做一次质量重算，避免新规则只能评估新数据。
 * 只写 data_quality_result，不修改原文章状态，属于只读审计。
 */
@Service
@Slf4j
public class QualityAuditService {

    @Resource
    private USStockRssMapper usStockRssMapper;

    @Resource
    private QualityRuleEngine qualityRuleEngine;

    @Resource
    private DataQualityService dataQualityService;

    @Resource
    private NewsProperties newsProperties;

    public int reaudit(Instant from, Instant to, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 5000));
        QueryWrapper<USStockRss> wrapper = new QueryWrapper<USStockRss>()
                .orderByDesc("pub_date_gmt")
                .last("LIMIT " + safeLimit);
        if (from != null) {
            wrapper.ge("pub_date_gmt", LocalDateTime.ofInstant(from, ZoneOffset.UTC));
        }
        if (to != null) {
            wrapper.lt("pub_date_gmt", LocalDateTime.ofInstant(to, ZoneOffset.UTC));
        }
        List<USStockRss> articles = usStockRssMapper.selectList(wrapper);
        LocalDateTime evaluatedAt = LocalDateTime.now(ZoneOffset.UTC);
        for (USStockRss article : articles) {
            List<QualityRuleResult> results = qualityRuleEngine.evaluate(article);
            dataQualityService.replaceResults(article.getId(), results, evaluatedAt);
        }
        log.info("质量重算完成 articles={}", articles.size());
        return articles.size();
    }
}
