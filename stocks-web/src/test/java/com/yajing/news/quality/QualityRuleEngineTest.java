package com.yajing.news.quality;

import com.yajing.entity.USStockRss;
import com.yajing.news.config.NewsProperties;
import com.yajing.news.util.SimHash;
import com.yajing.news.util.UrlNormalizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class QualityRuleEngineTest {

    private static final String LINK = "https://www.stocktitan.net/news/ACME/acme-announces-record-revenue.html";
    private AtomicBoolean urlExists;
    private List<USStockRss> candidates;
    private QualityRuleEngine engine;

    @BeforeEach
    void setUp() {
        urlExists = new AtomicBoolean(false);
        candidates = List.of();
        QualityDataProvider provider = new QualityDataProvider() {
            @Override
            public boolean existsByUrlHash(String urlHash, String excludeId) {
                return urlExists.get();
            }

            @Override
            public List<USStockRss> findRecentSimhashCandidates(String stockCode, LocalDateTime from, String excludeId) {
                return candidates;
            }
        };
        QualityRuleRegistry registry = new QualityRuleRegistry(
                new NewsProperties(), new DefaultResourceLoader());
        engine = new QualityRuleEngine(registry, provider);
    }

    @Test
    void validArticlePassesAllRules() {
        USStockRss article = validArticle();
        List<QualityRuleResult> results = engine.evaluate(article);
        assertThat(results).isNotEmpty();
        assertThat(results).allMatch(QualityRuleResult::passed,
                "所有规则应通过，失败项: " + results.stream().filter(r -> !r.passed()).toList());
    }

    @Test
    void missingRequiredTitleAndInvalidSourceFail() {
        USStockRss article = validArticle();
        article.setTitle(" ");
        article.setSource("unknown-source");
        Map<String, Boolean> result = engine.evaluate(article).stream()
                .collect(java.util.stream.Collectors.toMap(QualityRuleResult::ruleCode, QualityRuleResult::passed));
        assertThat(result.get("TITLE_REQUIRED")).isFalse();
        assertThat(result.get("SOURCE_WHITELIST")).isFalse();
        assertThat(result.get("LINK_URL_VALID")).isTrue();
    }

    @Test
    void timeOffsetMismatchIsDetected() {
        USStockRss article = validArticle();
        article.setPubDateBj(article.getPubDateGmt().plusHours(7));
        Map<String, Boolean> result = engine.evaluate(article).stream()
                .collect(java.util.stream.Collectors.toMap(QualityRuleResult::ruleCode, QualityRuleResult::passed));
        assertThat(result.get("BJ_TIME_OFFSET")).isFalse();
    }

    @Test
    void exactDuplicateAndSimhashDuplicateAreReported() {
        USStockRss article = validArticle();
        urlExists.set(true);
        USStockRss existing = validArticle();
        existing.setId("another");
        existing.setSimhash(SimHash.hex(article.getTitle()));
        existing.setUrlHash("different");
        candidates = List.of(existing);

        Map<String, Boolean> result = engine.evaluate(article).stream()
                .collect(java.util.stream.Collectors.toMap(QualityRuleResult::ruleCode, QualityRuleResult::passed));
        assertThat(result.get("URL_DEDUP")).isFalse();
        assertThat(result.get("SIMHASH_DEDUP")).isFalse();
    }

    @Test
    void staleArticleFailsTimelinessRule() {
        USStockRss article = validArticle();
        article.setPubDateGmt(LocalDateTime.now(ZoneOffset.UTC).minusHours(30));
        article.setPubDateBj(article.getPubDateGmt().plusHours(8));
        Map<String, Boolean> result = engine.evaluate(article).stream()
                .collect(java.util.stream.Collectors.toMap(QualityRuleResult::ruleCode, QualityRuleResult::passed));
        assertThat(result.get("INGEST_LATENCY")).isFalse();
    }

    private USStockRss validArticle() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        USStockRss article = new USStockRss();
        article.setId("2039333140164317185");
        article.setStockCode("ACME");
        article.setTitle("Acme Announces Record Revenue and Raises Guidance");
        article.setTitleZh("Acme 宣布创纪录营收并上调业绩指引");
        article.setLink(LINK);
        article.setSource("stocktitan");
        article.setPubDateGmt(now.minusMinutes(5));
        article.setPubDateBj(now.plusHours(8).minusMinutes(5));
        article.setFetchedAt(now);
        article.setUrlHash(UrlNormalizer.hash(LINK));
        article.setSimhash(SimHash.hex(article.getTitle()));
        article.setStatus("ACTIVE");
        return article;
    }
}
