package com.yajing.news.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.yajing.entity.USStockRss;
import com.yajing.mapper.USStockRssMapper;
import com.yajing.news.config.NewsProperties;
import com.yajing.news.model.NewsMessage;
import com.yajing.news.quality.QualityRuleEngine;
import com.yajing.news.quality.QualityRuleResult;
import com.yajing.news.quality.RuleSeverity;
import com.yajing.news.util.SimHash;
import com.yajing.news.util.UrlNormalizer;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

/**
 * 消费 news.raw 的核心业务：
 * 归一化 URL -> 精确幂等 -> 清洗/翻译 -> 规则执行 -> 事务落库 -> 发 news.clean。
 *
 * 幂等策略：
 * 1) url_hash 唯一键防并发重复；
 * 2) 已入库但 clean 未成功发送时，允许通过重放补发，修复“写库成功、发消息失败”的双写缝隙；
 * 3) 规则 ERROR（如标题为空、来源不在白名单）进入 QUARANTINED，不进入检索链路。
 */
@Service
@Slf4j
public class NewsIngestService {

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_QUARANTINED = "QUARANTINED";
    public static final String STATUS_DUPLICATE = "DUPLICATE";

    @Resource
    private USStockRssMapper usStockRssMapper;

    @Resource
    private NewsEventPublisher newsEventPublisher;

    @Resource
    private NewsTranslationService newsTranslationService;

    @Resource
    private QualityRuleEngine qualityRuleEngine;

    @Resource
    private NewsPersistenceService newsPersistenceService;

    @Resource
    private NewsProperties newsProperties;

    public IngestOutcome ingest(NewsMessage raw) {
        if (raw == null) {
            throw new IllegalArgumentException("news.raw 消息体为空");
        }
        String normalizedLink = UrlNormalizer.normalize(raw.getLink());
        String urlHash = UrlNormalizer.sha256(normalizedLink);
        USStockRss existing = findExisting(urlHash, normalizedLink);
        if (existing != null) {
            recoverCleanPublishIfNeeded(existing);
            return IngestOutcome.DUPLICATE;
        }
        if (raw.getPublishedAtMillis() == null || raw.getFetchedAtMillis() == null) {
            throw new IllegalArgumentException("发布时间/采集时间不能为空");
        }

        String title = resolveTitle(raw);
        if (title.length() > 2550) {
            throw new IllegalArgumentException("标题长度超过 2550 字符");
        }
        if (normalizedLink.length() > 255) {
            throw new IllegalArgumentException("URL 长度超过 255 字符");
        }
        String stockCode = StringUtils.trimToEmpty(raw.getStockCode()).toUpperCase(Locale.ROOT);
        String source = StringUtils.defaultIfBlank(raw.getSource(), newsProperties.getPipeline().getSource());
        String titleZh = newsTranslationService.translateOrNull(title);

        LocalDateTime publishedGmt = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(raw.getPublishedAtMillis()), ZoneOffset.UTC);
        LocalDateTime publishedBj = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(raw.getPublishedAtMillis()), ZoneId.of("Asia/Shanghai"));
        LocalDateTime fetchedAt = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(raw.getFetchedAtMillis()), ZoneOffset.UTC);

        String content = raw.getContent();
        USStockRss article = new USStockRss();
        article.setId(IdWorker.getIdStr());
        article.setStockCode(stockCode);
        article.setTitle(title);
        article.setTitleZh(titleZh);
        article.setLink(normalizedLink);
        article.setSource(source);
        article.setPubDateGmt(publishedGmt);
        article.setPubDateBj(publishedBj);
        article.setFetchedAt(fetchedAt);
        article.setUrlHash(urlHash);
        article.setContent(content);
        article.setContentHash(UrlNormalizer.sha256(title + "\n" + (content == null ? "" : content)));
        article.setSimhash(SimHash.hex(title));
        article.setTags(raw.getTopics() == null ? null : String.join(",", raw.getTopics()));

        List<QualityRuleResult> results = qualityRuleEngine.evaluate(article);
        boolean hasBlockingError = results.stream().anyMatch(
                r -> !r.passed() && r.severity() == RuleSeverity.ERROR);
        article.setStatus(hasBlockingError ? STATUS_QUARANTINED : STATUS_ACTIVE);

        try {
            newsPersistenceService.saveArticleWithQuality(article, results,
                    LocalDateTime.now(ZoneOffset.UTC));
        } catch (DuplicateKeyException e) {
            log.info("并发重复消息被 url_hash 唯一键拦截: {}", normalizedLink);
            return IngestOutcome.DUPLICATE;
        }

        if (hasBlockingError) {
            log.warn("资讯被隔离 articleId={} title={} ruleFailures={}", article.getId(), title,
                    results.stream().filter(r -> !r.passed()).count());
            return IngestOutcome.QUARANTINED;
        }
        publishCleanAndMark(article);
        return IngestOutcome.CREATED;
    }

    private USStockRss findExisting(String urlHash, String normalizedLink) {
        return usStockRssMapper.selectOne(new QueryWrapper<USStockRss>()
                .and(w -> w.eq("url_hash", urlHash).or().eq("link", normalizedLink))
                .last("LIMIT 1"));
    }

    /**
     * 只补发处于 ACTIVE 且 cleanPublishedAt 为空的记录；已被隔离的脏数据不会误发。
     */
    private void recoverCleanPublishIfNeeded(USStockRss existing) {
        if (!STATUS_ACTIVE.equals(existing.getStatus()) || existing.getCleanPublishedAt() != null) {
            return;
        }
        try {
            publishCleanAndMark(existing);
            log.info("补发 clean 事件成功 articleId={}", existing.getId());
        } catch (Exception e) {
            throw new IllegalStateException("补发 clean 事件失败 articleId=" + existing.getId(), e);
        }
    }

    private void publishCleanAndMark(USStockRss article) {
        NewsMessage clean = NewsMessage.builder()
                .articleId(article.getId())
                .stockCode(article.getStockCode())
                .title(article.getTitle())
                .titleZh(article.getTitleZh())
                .link(article.getLink())
                .source(article.getSource())
                .publishedAtMillis(article.getPubDateGmt().toInstant(ZoneOffset.UTC).toEpochMilli())
                .fetchedAtMillis(article.getFetchedAt().toInstant(ZoneOffset.UTC).toEpochMilli())
                .urlHash(article.getUrlHash())
                .contentHash(article.getContentHash())
                .simhash(article.getSimhash())
                .content(article.getContent())
                .build();
        newsEventPublisher.publishClean(clean);
        article.setCleanPublishedAt(LocalDateTime.now(ZoneOffset.UTC));
        usStockRssMapper.updateById(article);
    }

    private String resolveTitle(NewsMessage raw) {
        if (StringUtils.isNotBlank(raw.getTitle())) {
            return raw.getTitle().trim();
        }
        if (StringUtils.isNotBlank(raw.getRawTitle())) {
            return raw.getRawTitle().split("\\|")[0].trim();
        }
        return "";
    }

    public enum IngestOutcome {
        CREATED,
        DUPLICATE,
        QUARANTINED
    }
}
