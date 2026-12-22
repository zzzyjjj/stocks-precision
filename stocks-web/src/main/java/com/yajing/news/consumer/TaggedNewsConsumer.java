package com.yajing.news.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yajing.entity.USStockRss;
import com.yajing.mapper.USStockRssMapper;
import com.yajing.news.model.NewsMessage;
import com.yajing.news.search.NewsIndexService;
import com.yajing.news.service.NewsIngestService;
import com.yajing.news.service.NewsNotificationService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * news.tagged -> 更新 MySQL 标签 -> 写 ES -> 记录 indexedAt。
 * Python tagger 与 Java 索引消费者之间通过消息解耦，任意一方可独立扩容/重启。
 */
@Component
@Slf4j
public class TaggedNewsConsumer {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Resource
    private USStockRssMapper usStockRssMapper;

    @Resource
    private NewsIndexService newsIndexService;

    @Resource
    private NewsNotificationService newsNotificationService;

    @KafkaListener(topics = "${news.pipeline.tagged-topic}", groupId = "${news.pipeline.index-group}",
            containerFactory = "newsKafkaContainerFactory")
    public void onMessage(ConsumerRecord<String, String> record) {
        NewsMessage message;
        try {
            message = objectMapper.readValue(record.value(), NewsMessage.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("news.tagged JSON 格式非法", e);
        }
        if (StringUtils.isBlank(message.getArticleId())) {
            throw new IllegalArgumentException("articleId 不能为空");
        }
        USStockRss article = usStockRssMapper.selectById(message.getArticleId());
        if (article == null) {
            throw new IllegalArgumentException("文章不存在: " + message.getArticleId());
        }
        if (!NewsIngestService.STATUS_ACTIVE.equals(article.getStatus())) {
            log.info("跳过非 ACTIVE 文章的索引 articleId={} status={}", article.getId(), article.getStatus());
            return;
        }
        if (StringUtils.isBlank(message.getSentiment())) {
            throw new IllegalArgumentException("sentiment 不能为空 articleId=" + article.getId());
        }

        article.setSentiment(message.getSentiment());
        article.setTopics(join(message.getTopics()));
        article.setEntities(join(message.getEntities()));
        article.setImportance(message.getImportance());
        article.setSummary(message.getSummary());
        article.setLlmModel(message.getLlmModel());
        if (message.getTaggedAtMillis() != null) {
            article.setTaggedAt(LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(message.getTaggedAtMillis()), ZoneOffset.UTC));
        }
        // 让旧 MCP/前端继续可用的 tags 字段与 topics 保持一致
        article.setTags(join(message.getTopics()));
        usStockRssMapper.updateById(article);

        try {
            newsIndexService.upsert(article);
        } catch (Exception e) {
            throw new IllegalStateException("写入 Elasticsearch 失败 articleId=" + article.getId(), e);
        }
        article.setIndexedAt(LocalDateTime.now(ZoneOffset.UTC));
        usStockRssMapper.updateById(article);
        newsNotificationService.notifyIfNeeded(article);
        log.debug("文章已入库并写入 ES articleId={}", article.getId());
    }

    private String join(List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        return String.join(",", values);
    }
}
