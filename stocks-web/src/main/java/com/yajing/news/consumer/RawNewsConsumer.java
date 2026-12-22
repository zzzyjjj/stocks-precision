package com.yajing.news.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yajing.news.model.NewsMessage;
import com.yajing.news.service.NewsIngestService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * news.raw 消费者。解析失败抛 IllegalArgumentException（不可重试，直接进 DLQ），
 * 数据库/消息发送等瞬时错误会触发容器重试，超过次数后也进入 DLQ。
 */
@Component
@Slf4j
public class RawNewsConsumer {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Resource
    private NewsIngestService newsIngestService;

    @KafkaListener(topics = "${news.pipeline.raw-topic}", groupId = "${news.pipeline.clean-group}",
            containerFactory = "newsKafkaContainerFactory")
    public void onMessage(ConsumerRecord<String, String> record) {
        try {
            NewsMessage message = objectMapper.readValue(record.value(), NewsMessage.class);
            NewsIngestService.IngestOutcome outcome = newsIngestService.ingest(message);
            log.debug("news.raw 处理完成 key={} outcome={}", record.key(), outcome);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("news.raw JSON 格式非法", e);
        }
    }
}
