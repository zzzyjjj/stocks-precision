package com.yajing.news.monitor;

import com.yajing.news.config.NewsProperties;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.ListOffsetsResult;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 消费积压监控：用 AdminClient 计算每个消费组 committed offset 与 latest offset 的差值，
 * 以 news_kafka_consumer_lag{group=...} 暴露到 Micrometer/Prometheus。
 * 这样即使 Python tagger 不经过 Spring Kafka，也能被统一监控。
 */
@Slf4j
@Component
public class KafkaLagMonitor {

    private final String bootstrapServers;
    private final NewsProperties newsProperties;
    private final MeterRegistry meterRegistry;
    private final Map<String, AtomicLong> lagByGroup = new HashMap<>();
    private AdminClient adminClient;

    public KafkaLagMonitor(@Value("${spring.kafka.bootstrap-servers:127.0.0.1:9092}") String bootstrapServers,
                           NewsProperties newsProperties, MeterRegistry meterRegistry) {
        this.bootstrapServers = bootstrapServers;
        this.newsProperties = newsProperties;
        this.meterRegistry = meterRegistry;
    }

    @PostConstruct
    public void init() {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, 5000);
        properties.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 5000);
        adminClient = AdminClient.create(properties);
        for (String group : monitoredGroups()) {
            AtomicLong holder = new AtomicLong(0);
            lagByGroup.put(group, holder);
            Gauge.builder("news.kafka.consumer.lag", holder, AtomicLong::get)
                    .tag("group", group)
                    .description("Kafka consumer group lag (latest - committed)")
                    .register(meterRegistry);
        }
    }

    @Scheduled(initialDelayString = "${news.pipeline.lag-monitor-initial-delay-ms:15000}",
            fixedDelayString = "${news.pipeline.lag-monitor-interval-ms:30000}")
    public void sample() {
        for (String group : monitoredGroups()) {
            try {
                long lag = groupLag(group);
                AtomicLong holder = lagByGroup.computeIfAbsent(group, key -> new AtomicLong());
                holder.set(lag);
                if (lag > 0) {
                    log.warn("Kafka 消费积压 group={} lag={}", group, lag);
                }
            } catch (Exception e) {
                log.debug("读取 Kafka group lag 失败 group={}: {}", group, e.getMessage());
            }
        }
    }

    private long groupLag(String group) throws Exception {
        Map<TopicPartition, OffsetAndMetadata> committed =
                adminClient.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata()
                        .get(5, TimeUnit.SECONDS);
        if (committed == null || committed.isEmpty()) {
            return 0L;
        }
        Map<TopicPartition, OffsetSpec> request = new HashMap<>();
        committed.keySet().forEach(tp -> request.put(tp, OffsetSpec.latest()));
        ListOffsetsResult latest = adminClient.listOffsets(request);
        long lag = 0L;
        for (Map.Entry<TopicPartition, OffsetAndMetadata> entry : committed.entrySet()) {
            Long endOffset = latest.partitionResult(entry.getKey()).get(5, TimeUnit.SECONDS).offset();
            lag += Math.max(0L, endOffset - entry.getValue().offset());
        }
        return lag;
    }

    private Set<String> monitoredGroups() {
        Set<String> groups = new LinkedHashSet<>();
        groups.add(newsProperties.getPipeline().getCleanGroup());
        groups.add(newsProperties.getPipeline().getIndexGroup());
        groups.add(newsProperties.getPipeline().getTaggerGroup());
        return groups;
    }

    @PreDestroy
    public void close() {
        if (adminClient != null) {
            adminClient.close();
        }
    }
}
