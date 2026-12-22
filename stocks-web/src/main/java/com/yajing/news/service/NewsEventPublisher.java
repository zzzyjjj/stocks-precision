package com.yajing.news.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yajing.news.config.NewsProperties;
import com.yajing.news.model.NewsMessage;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 统一封装 Kafka 发送。同步等待 broker ack，失败抛异常交给调用方/定时任务重试；
 * 比“发后即忘”更适合需要显式恢复的双写场景。
 */
@Component
public class NewsEventPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final NewsProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public NewsEventPublisher(KafkaTemplate<String, String> newsKafkaTemplate, NewsProperties properties) {
        this.kafkaTemplate = newsKafkaTemplate;
        this.properties = properties;
    }

    public void publishRaw(NewsMessage message) {
        String key = message.getUrlHash() != null ? message.getUrlHash() : message.getStockCode();
        publish(properties.getPipeline().getRawTopic(), key, message);
    }

    public void publishClean(NewsMessage message) {
        publish(properties.getPipeline().getCleanTopic(), message.getArticleId(), message);
    }

    private void publish(String topic, String key, NewsMessage message) {
        try {
            String payload = objectMapper.writeValueAsString(message);
            kafkaTemplate.send(topic, key, payload)
                    .get(properties.getPipeline().getSendTimeoutSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("发送 Kafka 消息被中断: " + topic, e);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Kafka 消息序列化失败", e);
        } catch (Exception e) {
            throw new IllegalStateException("发送 Kafka 消息失败: " + topic, e);
        }
    }
}
