package com.yajing.news.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 资讯在 Kafka 中流转的统一消息体。
 * raw / clean / tagged 三个阶段共用同一结构，未产生的字段为 null。
 * 时间统一使用 epoch millis，避免 Java / Python 之间的时区歧义。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class NewsMessage {

    private String articleId;
    private String stockCode;
    private String rawTitle;
    private String title;
    private String titleZh;
    private String link;
    private String source;
    private Long publishedAtMillis;
    private Long fetchedAtMillis;

    private String urlHash;
    private String contentHash;
    private String simhash;
    private String content;

    private String sentiment;
    private List<String> topics;
    private List<String> entities;
    private Integer importance;
    private String summary;
    private String llmModel;
    private Long taggedAtMillis;
}
