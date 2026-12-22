package com.yajing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.LocalDateTime;

/**
 * @description:
 * @author: 朱雅静
 * @date: 2026/3/22 23:06
 */
@Data
@ToString
@NoArgsConstructor
@AllArgsConstructor
@TableName("us_stock_rss")
public class USStockRss {

    @TableId(type = IdType.ASSIGN_ID)
    private String id;
    private String stockCode;
    private String title;
    private String titleZh;
    private String link;
    private LocalDateTime pubDateGmt;
    private LocalDateTime pubDateBj;
    private String tags;

    // ---- 资讯精准性平台新增字段 ----
    /** 数据来源，例如 stocktitan */
    private String source;
    /** 归一化 URL 的 SHA-256，数据库唯一键，负责精确幂等 */
    private String urlHash;
    /** 原始标题清洗后的 SimHash（16 位十六进制），用于近似重复告警 */
    private String simhash;
    /** 标题/正文内容指纹，便于后续做 LLM 结果缓存 */
    private String contentHash;
    /** 可选的正文 */
    private String content;
    /** POSITIVE / NEUTRAL / NEGATIVE / UNKNOWN */
    private String sentiment;
    /** LLM/规则打标得到的话题，逗号分隔 */
    private String topics;
    /** LLM/规则打标得到的实体，逗号分隔 */
    private String entities;
    /** 重要度 1-5 */
    private Integer importance;
    /** LLM 摘要 */
    private String summary;
    /** 打标模型或规则版本 */
    private String llmModel;
    private LocalDateTime taggedAt;
    private LocalDateTime fetchedAt;
    /** clean 事件成功投递 Kafka 的时间 */
    private LocalDateTime cleanPublishedAt;
    /** tagged 事件成功写入 ES 的时间 */
    private LocalDateTime indexedAt;
    /** 是否已经发送通知，避免重复推送 */
    private LocalDateTime notifiedAt;
    /** ACTIVE / QUARANTINED / DUPLICATE */
    private String status;
    /** 被判定为重复时的主记录 id */
    private String duplicateOf;

}
