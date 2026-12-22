package com.yajing.news.controller;

import com.yajing.news.search.NewsSearchQuery;
import com.yajing.news.search.NewsSearchResponse;
import com.yajing.news.search.NewsSearchService;
import jakarta.annotation.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.Instant;

/**
 * 检索 API，所有参数都走 query string，只读、无副作用。
 * 分页：首次不传 cursor；后续把返回的 cursor 原样带上，不支持 from 深分页。
 */
@RestController
@RequestMapping("/api/news")
public class NewsSearchController {

    @Resource
    private NewsSearchService newsSearchService;

    @GetMapping("/search")
    public NewsSearchResponse search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String stockCode,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String sentiment,
            @RequestParam(required = false) String topic,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant publishedAfter,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant publishedBefore,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String cursor
    ) throws IOException {
        NewsSearchQuery query = NewsSearchQuery.builder()
                .q(q)
                .stockCode(stockCode)
                .source(source)
                .sentiment(sentiment)
                .topic(topic)
                .publishedAfterMillis(publishedAfter == null ? null : publishedAfter.toEpochMilli())
                .publishedBeforeMillis(publishedBefore == null ? null : publishedBefore.toEpochMilli())
                .pageSize(pageSize)
                .cursor(cursor)
                .build();
        return newsSearchService.search(query);
    }
}
