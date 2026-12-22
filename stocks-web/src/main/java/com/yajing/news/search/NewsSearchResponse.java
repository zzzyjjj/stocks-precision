package com.yajing.news.search;

import java.util.List;
import java.util.Map;

/**
 * 检索结果。cursor 为空表示没有下一页；不支持 from 深分页。
 */
public record NewsSearchResponse(
        long total,
        int pageSize,
        String cursor,
        long tookMs,
        List<NewsHit> hits,
        Map<String, List<Bucket>> aggregations
) {

    public record NewsHit(
            String id,
            String stockCode,
            String title,
            String titleZh,
            String summary,
            String link,
            String source,
            String sentiment,
            List<String> topics,
            List<String> entities,
            Integer importance,
            String llmModel,
            String publishedAt,
            String fetchedAt,
            Map<String, List<String>> highlights
    ) {
    }

    public record Bucket(String key, long docCount) {
    }
}
