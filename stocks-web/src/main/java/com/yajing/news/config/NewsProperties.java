package com.yajing.news.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 股票资讯精准性平台配置。所有中间件地址都支持环境变量覆盖，便于 Docker / CI / 本机切换。
 */
@Data
@ConfigurationProperties(prefix = "news")
public class NewsProperties {

    private Pipeline pipeline = new Pipeline();
    private Search search = new Search();
    private Quality quality = new Quality();
    private Reconcile reconcile = new Reconcile();
    private Agent agent = new Agent();

    @Data
    public static class Pipeline {
        private String source = "stocktitan";
        private String rssUrl = "https://www.stocktitan.net/rss";
        private boolean collectEnabled = true;
        private String collectCron = "*/59 * * * * ?";
        private String rawTopic = "news.raw";
        private String cleanTopic = "news.clean";
        private String taggedTopic = "news.tagged";
        private String dlqTopic = "news.dlq";
        private String cleanGroup = "news-cleaner";
        private String indexGroup = "news-indexer";
        private String taggerGroup = "news-tagger";
        private int partitions = 3;
        private int consumerConcurrency = 3;
        private int retryAttempts = 3;
        private long retryBackoffMs = 1000;
        private long sendTimeoutSeconds = 5;
        private Translation translation = new Translation();
        private Notify notify = new Notify();
        private Admin admin = new Admin();
    }

    @Data
    public static class Translation {
        private boolean enabled = true;
        private int retries = 2;
        private long retryBackoffMs = 300;
    }

    @Data
    public static class Notify {
        private boolean enabled = true;
    }

    @Data
    public static class Admin {
        /** 非空时，管理接口必须携带 X-Admin-Token。本地演示默认为空。 */
        private String token = "";
    }

    @Data
    public static class Search {
        /** 逗号分隔的 Elasticsearch HTTP 地址 */
        private String uris = "http://127.0.0.1:9200";
        private String index = "stock_news_v1";
        private String alias = "stock_news_read";
        private int connectTimeoutMs = 2000;
        private int requestTimeoutMs = 5000;
        private int reindexBatchSize = 500;
        private int maxPageSize = 100;
    }

    @Data
    public static class Quality {
        private String rulesFile = "classpath:quality-rules.yml";
    }

    @Data
    public static class Reconcile {
        private boolean enabled = true;
        private String cron = "0 */10 * * * ?";
        private int lookbackHours = 24;
        private int sampleSize = 500;
        private int graceMinutes = 5;
    }

    @Data
    public static class Agent {
        // 站内问答独立于 tagger 的 LLM_* 配置，避免只配置问答时误开启全量文章 LLM 打标。
        private String baseUrl = "https://api.deepseek.com";
        private String apiKey = "";
        private String model = "deepseek-chat";
    }
}
