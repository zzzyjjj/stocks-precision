package com.yajing.news.search;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class NewsSearchQuery {
    private String q;
    private String stockCode;
    private String source;
    private String sentiment;
    private String topic;
    private Long publishedAfterMillis;
    private Long publishedBeforeMillis;
    private Integer pageSize;
    private String cursor;
}
