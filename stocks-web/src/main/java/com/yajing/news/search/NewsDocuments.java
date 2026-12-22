package com.yajing.news.search;

import com.yajing.entity.USStockRss;
import org.apache.commons.lang3.StringUtils;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * MySQL 写模型 -> ES 读模型的唯一转换入口，避免多处拼装字段不一致。
 */
public final class NewsDocuments {

    private NewsDocuments() {
    }

    public static NewsDocument from(USStockRss article, long indexedAtMillis) {
        Long publishedAt = article.getPubDateGmt() == null ? null
                : article.getPubDateGmt().toInstant(ZoneOffset.UTC).toEpochMilli();
        Long fetchedAt = article.getFetchedAt() == null ? null
                : article.getFetchedAt().toInstant(ZoneOffset.UTC).toEpochMilli();
        return NewsDocument.builder()
                .id(article.getId())
                .stockCode(article.getStockCode())
                .title(article.getTitle())
                .titleZh(article.getTitleZh())
                .summary(article.getSummary())
                .content(article.getContent())
                .link(article.getLink())
                .source(article.getSource())
                .tags(split(article.getTags()))
                .sentiment(article.getSentiment())
                .topics(split(article.getTopics()))
                .entities(split(article.getEntities()))
                .importance(article.getImportance())
                .llmModel(article.getLlmModel())
                .status(article.getStatus())
                .publishedAt(publishedAt == null ? null : Instant.ofEpochMilli(publishedAt).toString())
                .publishedAtMillis(publishedAt == null ? 0L : publishedAt)
                .fetchedAt(fetchedAt == null ? null : Instant.ofEpochMilli(fetchedAt).toString())
                .fetchedAtMillis(fetchedAt == null ? 0L : fetchedAt)
                .taggedAtMillis(article.getTaggedAt() == null ? null
                        : article.getTaggedAt().toInstant(ZoneOffset.UTC).toEpochMilli())
                .indexedAtMillis(indexedAtMillis)
                .urlHash(article.getUrlHash())
                .contentHash(article.getContentHash())
                .simhash(article.getSimhash())
                .build();
    }

    private static List<String> split(String value) {
        if (StringUtils.isBlank(value)) {
            return new ArrayList<>();
        }
        return new ArrayList<>(Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(StringUtils::isNotBlank)
                .toList());
    }
}
