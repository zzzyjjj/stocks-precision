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
        List<SyndEntry> entries = fetchRssReed(newsProperties.getPipeline().getRssUrl());
        if (entries == null || entries.isEmpty()) {
            log.warn("RSS 列表为空");
            return;
        }
        long fetchedAt = System.currentTimeMillis();
        List<NewsMessage> messages = new ArrayList<>();
        for (SyndEntry entry : entries) {
            try {
                messages.add(toRawMessage(entry, fetchedAt));
            } catch (Exception e) {
                log.warn("跳过无法解析的 RSS 条目 title={} link={}: {}", entry.getTitle(), entry.getLink(), e.getMessage());
            }
        }
        messages.forEach(newsEventPublisher::publishRaw);
        log.info("RSS 采集完成，发送 news.raw {} 条", messages.size());
    }

    private NewsMessage toRawMessage(SyndEntry entry, long fetchedAt) {
        String rawTitle = entry.getTitle();
        String link = entry.getLink();
        if (StringUtils.isBlank(rawTitle) || StringUtils.isBlank(link)) {
            throw new IllegalArgumentException("标题或链接为空");
        }
        Date publishedDate = entry.getPublishedDate() != null ? entry.getPublishedDate() : entry.getUpdatedDate();
        if (publishedDate == null) {
            throw new IllegalArgumentException("发布时间为空");
        }
        String parsedTitle = getStockTitle(rawTitle);
        String stockCode = getStockCode(rawTitle);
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
     * RSS 标题格式：{title} | {CODE} Stock News
     */
    private String getStockTitle(String title) {
        return title.split("\\|")[0].trim();
    }

    private String getStockCode(String title) {
        String[] titleArr = title.split("\\|");
        String stockStr = titleArr[titleArr.length - 1].trim();
        if (titleArr.length < 2) {
            return "";
        }
        return stockStr.split("Stock News")[0].trim();
    }
}
