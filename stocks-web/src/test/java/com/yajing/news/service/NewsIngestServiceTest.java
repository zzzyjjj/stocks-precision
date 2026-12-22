package com.yajing.news.service;

import com.yajing.entity.USStockRss;
import com.yajing.mapper.USStockRssMapper;
import com.yajing.news.config.NewsProperties;
import com.yajing.news.model.NewsMessage;
import com.yajing.news.quality.QualityRuleEngine;
import com.yajing.news.quality.QualityRuleResult;
import com.yajing.news.quality.RuleSeverity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NewsIngestServiceTest {

    @Mock
    private USStockRssMapper usStockRssMapper;
    @Mock
    private NewsEventPublisher newsEventPublisher;
    @Mock
    private NewsTranslationService newsTranslationService;
    @Mock
    private QualityRuleEngine qualityRuleEngine;
    @Mock
    private NewsPersistenceService newsPersistenceService;
    @Spy
    private NewsProperties newsProperties = new NewsProperties();
    @InjectMocks
    private NewsIngestService newsIngestService;

    @Test
    void createdArticleIsNormalizedTranslatedPersistedAndPublished() {
        when(newsTranslationService.translateOrNull(anyString())).thenReturn("Acme 宣布创纪录营收");
        when(qualityRuleEngine.evaluate(any())).thenReturn(List.of(pass("TITLE_REQUIRED")));

        NewsIngestService.IngestOutcome outcome = newsIngestService.ingest(rawMessage());

        assertThat(outcome).isEqualTo(NewsIngestService.IngestOutcome.CREATED);
        ArgumentCaptor<USStockRss> captor = ArgumentCaptor.forClass(USStockRss.class);
        verify(newsPersistenceService).saveArticleWithQuality(captor.capture(), anyList(), any());
        USStockRss saved = captor.getValue();
        assertThat(saved.getTitleZh()).isEqualTo("Acme 宣布创纪录营收");
        assertThat(saved.getUrlHash()).hasSize(64);
        assertThat(saved.getStatus()).isEqualTo(NewsIngestService.STATUS_ACTIVE);
        assertThat(saved.getPubDateBj()).isEqualTo(saved.getPubDateGmt().plusHours(8));
        assertThat(saved.getSimhash()).hasSize(16);
        verify(newsEventPublisher).publishClean(any(NewsMessage.class));
        verify(usStockRssMapper).updateById(saved);
    }

    @Test
    void duplicateWithMissingCleanPointerIsRepublishedForCrashRecovery() {
        USStockRss existing = existingActiveArticle();
        when(usStockRssMapper.selectOne(any())).thenReturn(existing);

        NewsIngestService.IngestOutcome outcome = newsIngestService.ingest(rawMessage());

        assertThat(outcome).isEqualTo(NewsIngestService.IngestOutcome.DUPLICATE);
        verify(newsEventPublisher).publishClean(any(NewsMessage.class));
        verify(usStockRssMapper).updateById(existing);
        verify(newsPersistenceService, never()).saveArticleWithQuality(any(), anyList(), any());
    }

    @Test
    void errorRuleResultIsQuarantinedAndNeverPublished() {
        when(newsTranslationService.translateOrNull(anyString())).thenReturn(null);
        when(qualityRuleEngine.evaluate(any())).thenReturn(List.of(
                failed("TITLE_REQUIRED", RuleSeverity.ERROR)));

        NewsIngestService.IngestOutcome outcome = newsIngestService.ingest(rawMessage());

        assertThat(outcome).isEqualTo(NewsIngestService.IngestOutcome.QUARANTINED);
        ArgumentCaptor<USStockRss> captor = ArgumentCaptor.forClass(USStockRss.class);
        verify(newsPersistenceService).saveArticleWithQuality(captor.capture(), anyList(), any());
        assertThat(captor.getValue().getStatus()).isEqualTo(NewsIngestService.STATUS_QUARANTINED);
        verify(newsEventPublisher, never()).publishClean(any());
    }

    @Test
    void warnRuleResultDoesNotBlockPipeline() {
        when(newsTranslationService.translateOrNull(anyString())).thenReturn(null);
        when(qualityRuleEngine.evaluate(any())).thenReturn(List.of(
                failed("TITLE_ZH_REQUIRED", RuleSeverity.WARN)));

        NewsIngestService.IngestOutcome outcome = newsIngestService.ingest(rawMessage());

        assertThat(outcome).isEqualTo(NewsIngestService.IngestOutcome.CREATED);
        verify(newsEventPublisher).publishClean(any(NewsMessage.class));
    }

    private NewsMessage rawMessage() {
        long now = Instant.now().toEpochMilli();
        return NewsMessage.builder()
                .rawTitle("Acme Announces Record Revenue | ACME Stock News")
                .title("Acme Announces Record Revenue")
                .stockCode("acme")
                .link("https://www.stocktitan.net/news/ACME/acme-announces-record-revenue.html?utm_source=test")
                .source("stocktitan")
                .publishedAtMillis(now - 10 * 60_000L)
                .fetchedAtMillis(now)
                .build();
    }

    private USStockRss existingActiveArticle() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        USStockRss article = new USStockRss();
        article.setId("legacy-1");
        article.setStockCode("ACME");
        article.setTitle("Acme Announces Record Revenue");
        article.setTitleZh("Acme 宣布创纪录营收");
        article.setLink("https://www.stocktitan.net/news/ACME/acme-announces-record-revenue.html");
        article.setSource("stocktitan");
        article.setPubDateGmt(now.minusMinutes(10));
        article.setPubDateBj(now.plusHours(8).minusMinutes(10));
        article.setFetchedAt(now);
        article.setStatus(NewsIngestService.STATUS_ACTIVE);
        article.setCleanPublishedAt(null);
        article.setUrlHash("hash");
        article.setContentHash("content-hash");
        article.setSimhash("0123456789abcdef");
        return article;
    }

    private QualityRuleResult pass(String code) {
        return new QualityRuleResult(code, "COMPLETENESS", RuleSeverity.ERROR, true, "title", null);
    }

    private QualityRuleResult failed(String code, RuleSeverity severity) {
        return new QualityRuleResult(code, "COMPLETENESS", severity, false, "title", "失败");
    }
}
