package com.yajing.news.quality;

import com.yajing.entity.USStockRss;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 去重规则所需的查询能力。抽成接口后，规则引擎可以脱离数据库做单元测试。
 */
public interface QualityDataProvider {

    boolean existsByUrlHash(String urlHash, String excludeId);

    List<USStockRss> findRecentSimhashCandidates(String stockCode, LocalDateTime from, String excludeId);
}
