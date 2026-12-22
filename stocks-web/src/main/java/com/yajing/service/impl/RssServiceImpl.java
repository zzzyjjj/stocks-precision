package com.yajing.service.impl;

import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.io.SyndFeedInput;
import com.rometools.rome.io.XmlReader;
import com.yajing.news.config.NewsProperties;
import com.yajing.news.model.NewsMessage;
import com.yajing.news.service.NewsEventPublisher;
import com.yajing.news.util.UrlNormalizer;
import com.yajing.service.RssService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * 采集职责：只负责抓 RSS 并发送 news.raw，不再在采集线程里同步翻译、
 * 抓标签、写库和发钉钉。这样采集可快速重试，耗时/易失败的步骤由后续消费者处理。
 */
@Service
@Slf4j
public class RssServiceImpl implements RssService {

    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 StocksPrecision/1.0";

    @Resource
    private NewsEventPublisher newsEventPublisher;

    @Resource
    private NewsProperties newsProperties;

    @Override
    public void displayRss() throws Exception {
        List<FeedSpec> feeds = parseFeedSpecs(newsProperties.getPipeline().getRssUrl());
        if (feeds.isEmpty()) {
            log.warn("未配置 RSS 源");
            return;
        }
        long fetchedAt = System.currentTimeMillis();
        List<NewsMessage> messages = new ArrayList<>();
        int succeededFeeds = 0;
        Exception firstFailure = null;
        for (FeedSpec feed : feeds) {
            try {
                List<SyndEntry> entries = fetchRssReed(feed.url());
                succeededFeeds++;
                if (entries == null || entries.isEmpty()) {
                    log.warn("RSS 列表为空 url={}", feed.url());
                    continue;
                }
                for (SyndEntry entry : entries) {
                    try {
                        messages.add(toRawMessage(entry, fetchedAt, feed.symbol()));
                    } catch (Exception e) {
                        log.warn("跳过无法解析的 RSS 条目 title={} link={}: {}", entry.getTitle(), entry.getLink(), e.getMessage());
                    }
                }
            } catch (Exception e) {
                if (firstFailure == null) {
                    firstFailure = e;
                }
                log.error("RSS 源抓取失败 url={}", feed.url(), e);
            }
        }
        if (succeededFeeds == 0 && firstFailure != null) {
            throw firstFailure;
        }
        if (messages.isEmpty()) {
            log.warn("本轮 RSS 采集没有可发送条目");
            return;
        }
        messages.forEach(newsEventPublisher::publishRaw);
        log.info("RSS 采集完成，发送 news.raw {} 条", messages.size());
    }

    /**
     * 支持分号分隔多个 RSS 源：{@code SYMBOL|https://...;SYMBOL2|https://...}。
     * 没有 SYMBOL 前缀时沿用原标题中的股票代码解析（StockTitan 兼容）。
     */
    static List<FeedSpec> parseFeedSpecs(String rawFeeds) {
        List<FeedSpec> feeds = new ArrayList<>();
        if (StringUtils.isBlank(rawFeeds)) {
            return feeds;
        }
        for (String candidate : rawFeeds.split(";")) {
            String spec = candidate.trim();
            if (spec.isEmpty()) {
                continue;
            }
            String symbol = null;
            String url = spec;
            int separator = spec.indexOf('|');
            if (separator > 0) {
                String prefix = spec.substring(0, separator).trim();
                String rest = spec.substring(separator + 1).trim();
                if (!prefix.isEmpty() && (rest.startsWith("http://") || rest.startsWith("https://"))) {
                    symbol = prefix.toUpperCase(Locale.ROOT);
                    url = rest;
                }
            }
            feeds.add(new FeedSpec(symbol, url));
        }
        return feeds;
    }

    private NewsMessage toRawMessage(SyndEntry entry, long fetchedAt, String stockCodeOverride) {
        String rawTitle = entry.getTitle();
        String link = entry.getLink();
        if (StringUtils.isBlank(rawTitle) || StringUtils.isBlank(link)) {
            throw new IllegalArgumentException("标题或链接为空");
        }
        Date publishedDate = entry.getPublishedDate() != null ? entry.getPublishedDate() : entry.getUpdatedDate();
        if (publishedDate == null) {
            throw new IllegalArgumentException("发布时间为空");
        }
        String parsedTitle = extractStockTitle(rawTitle);
        String stockCode = StringUtils.isNotBlank(stockCodeOverride)
                ? stockCodeOverride
                : extractStockCode(rawTitle);
        return NewsMessage.builder()
                .rawTitle(rawTitle.trim())
                .title(parsedTitle)
                .stockCode(stockCode)
                .link(link.trim())
                .source(newsProperties.getPipeline().getSource())
                .publishedAtMillis(publishedDate.getTime())
                .fetchedAtMillis(fetchedAt)
                .urlHash(UrlNormalizer.hashOrNull(link))
                .build();
    }

    @Override
    public List<SyndEntry> fetchRssReed(String rssUrl) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) URI.create(rssUrl).toURL().openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(10000);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml, */*");
        connection.setRequestProperty("Accept-Encoding", "gzip");
        int status = connection.getResponseCode();
        if (status != HttpURLConnection.HTTP_OK) {
            throw new IOException("RSS 源返回 HTTP " + status);
        }
        // StockTitan 现在返回 gzip，直接 XmlReader(URL) 会把压缩字节当 XML，报“前言中不允许有内容”。
        String encoding = connection.getContentEncoding();
        InputStream stream = connection.getInputStream();
        if (encoding != null && encoding.toLowerCase(Locale.ROOT).contains("gzip")) {
            stream = new GZIPInputStream(stream);
        }
        SyndFeedInput input = new SyndFeedInput();
        try (InputStream in = stream; Reader reader = new XmlReader(in, true)) {
            SyndFeed feed = input.build(reader);
            return feed.getEntries();
        }
    }

    /**
     * StockTitan 标题格式：{title} | {CODE} Stock News。
     * 其他 RSS 源没有这个后缀时保留完整标题，避免把标题中的普通 "|" 截断。
     */
    static String extractStockTitle(String title) {
        String[] titleParts = title.split("\\|");
        if (titleParts.length >= 2 && titleParts[titleParts.length - 1].trim().contains("Stock News")) {
            return titleParts[0].trim();
        }
        return title.trim();
    }

    static String extractStockCode(String title) {
        String[] titleParts = title.split("\\|");
        if (titleParts.length >= 2) {
            String tail = titleParts[titleParts.length - 1].trim();
            int suffix = tail.indexOf("Stock News");
            if (suffix > 0) {
                return tail.substring(0, suffix).trim();
            }
        }
        return "";
    }

    record FeedSpec(String symbol, String url) {
    }
}
