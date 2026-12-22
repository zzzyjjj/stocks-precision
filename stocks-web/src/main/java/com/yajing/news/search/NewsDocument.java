package com.yajing.news.search;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * ES _source 结构。字段名与 mappings/stock-news-index.json 保持一致（dynamic=strict）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class NewsDocument {

    private String id;
    private String stockCode;
    private String title;
    private String titleZh;
    private String summary;
    private String content;
    private String link;
    private String source;
    private List<String> tags;
    private String sentiment;
    private List<String> topics;
    private List<String> entities;
    private Integer importance;
    private String llmModel;
    private String status;
    private String publishedAt;
    private long publishedAtMillis;
    private String fetchedAt;
    private long fetchedAtMillis;
    private Long taggedAtMillis;
    private long indexedAtMillis;
    private String urlHash;
    private String contentHash;
    private String simhash;
}
