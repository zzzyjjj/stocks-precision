package com.yajing.news.config;

import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.errors.TopicExistsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 显式创建四个 topic（raw/clean/tagged 各 3 分区，dlq 1 分区）。
 * Boot 的 KafkaAdmin 在 broker 不可用时会阻塞启动，因此关闭其 auto-create，
 * 改在应用就绪后尝试；失败则每分钟重试一次，Kafka 恢复后自动补齐。
 */
@Slf4j
@Component
public class NewsKafkaInitializer {

    @Value("${spring.kafka.bootstrap-servers:127.0.0.1:9092}")
    private String bootstrapServers;

    @Resource
    private NewsProperties newsProperties;

    private final AtomicBoolean ready = new AtomicBoolean(false);
    private AdminClient adminClient;

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        ensureTopics();
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    public void retryIfNeeded() {
        if (!ready.get()) {
            ensureTopics();
        }
    }

    public synchronized void ensureTopics() {
        if (ready.get()) {
            return;
        }
        try {
            AdminClient admin = adminClient();
            Set<String> existing = admin.listTopics().names().get(3, TimeUnit.SECONDS);
            List<NewTopic> missing = new ArrayList<>();
            NewsProperties.Pipeline pipeline = newsProperties.getPipeline();
            for (String topic : List.of(pipeline.getRawTopic(), pipeline.getCleanTopic(),
                    pipeline.getTaggedTopic())) {
                if (!existing.contains(topic)) {
                    missing.add(new NewTopic(topic, pipeline.getPartitions(), (short) 1));
                }
            }
            if (!existing.contains(pipeline.getDlqTopic())) {
                // 跟源 topic 一样分区，DLT 保留原分区时不用再回退到随机分区
                missing.add(new NewTopic(pipeline.getDlqTopic(), pipeline.getPartitions(), (short) 1));
            }
            if (missing.isEmpty()) {
                log.info("Kafka topics 已就绪: {}/{}/{}/{}", pipeline.getRawTopic(), pipeline.getCleanTopic(),
                        pipeline.getTaggedTopic(), pipeline.getDlqTopic());
                ready.set(true);
                return;
            }
            try {
                admin.createTopics(missing).all().get(5, TimeUnit.SECONDS);
                log.info("Kafka topics 创建完成: {}", missing.stream().map(NewTopic::name).toList());
                ready.set(true);
            } catch (Exception e) {
                if (e.getCause() instanceof TopicExistsException) {
                    ready.set(true);
                } else {
                    throw e;
                }
            }
        } catch (Exception e) {
            log.warn("Kafka topics 暂不可用，稍后重试: {}", e.getMessage());
        }
    }

    private AdminClient adminClient() {
        if (adminClient == null) {
            Properties properties = new Properties();
            properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
            properties.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, 2000);
            properties.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 3000);
            adminClient = AdminClient.create(properties);
        }
        return adminClient;
    }

    @PreDestroy
    public void close() {
        if (adminClient != null) {
            adminClient.close();
        }
    }
}
