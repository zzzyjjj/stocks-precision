package com.yajing.news.service;

import com.yajing.entity.USStockRss;
import com.yajing.mapper.USStockRssMapper;
import com.yajing.news.quality.QualityRuleResult;
import com.yajing.service.DataQualityService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 把“文章 + 质量执行结果”放在同一个事务里，避免只落文章不落质量明细。
 */
@Service
public class NewsPersistenceService {

    @Resource
    private USStockRssMapper usStockRssMapper;

    @Resource
    private DataQualityService dataQualityService;

    @Transactional
    public void saveArticleWithQuality(USStockRss article, List<QualityRuleResult> results,
                                       LocalDateTime evaluatedAt) {
        usStockRssMapper.insert(article);
        dataQualityService.replaceResults(article.getId(), results, evaluatedAt);
    }
}
