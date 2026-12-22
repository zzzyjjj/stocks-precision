-- 股票资讯精准性平台初始 schema（Docker Compose 新环境使用）
-- 存量环境请使用 migrations/001_news_platform_upgrade.sql
CREATE DATABASE IF NOT EXISTS stocks DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE stocks;

CREATE TABLE IF NOT EXISTS collect_sync (
    id BIGINT NOT NULL AUTO_INCREMENT,
    external_id VARCHAR(128) NOT NULL,
    action VARCHAR(16) DEFAULT NULL,
    name VARCHAR(255) DEFAULT NULL,
    category VARCHAR(255) DEFAULT NULL,
    category_name VARCHAR(255) DEFAULT NULL,
    longitude DOUBLE DEFAULT NULL,
    latitude DOUBLE DEFAULT NULL,
    collect_time DATETIME DEFAULT NULL,
    update_time DATETIME DEFAULT NULL,
    is_deleted TINYINT DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_collect_external_id (external_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS us_stock_rss (
    id VARCHAR(64) NOT NULL,
    stock_code VARCHAR(64) NOT NULL COMMENT '股票代码，例如 TSLA / NVDA / NEGG',
    title VARCHAR(2550) NOT NULL COMMENT '清洗后的英文标题',
    title_zh VARCHAR(2550) DEFAULT NULL COMMENT '中文标题',
    link VARCHAR(255) DEFAULT NULL COMMENT '归一化后的原文链接',
    source VARCHAR(64) NOT NULL DEFAULT 'stocktitan' COMMENT '数据来源',
    pub_date_gmt DATETIME NOT NULL COMMENT '发布时间（GMT）',
    pub_date_bj DATETIME NOT NULL COMMENT '发布时间（北京时间）',
    tags VARCHAR(1024) DEFAULT NULL COMMENT '标签/话题，便于兼容旧 MCP',
    url_hash CHAR(64) DEFAULT NULL COMMENT '归一化 URL 的 SHA-256（唯一键）',
    simhash CHAR(16) DEFAULT NULL COMMENT '标题 SimHash',
    content_hash CHAR(64) DEFAULT NULL COMMENT '标题+正文指纹',
    content LONGTEXT DEFAULT NULL,
    sentiment VARCHAR(16) DEFAULT NULL COMMENT 'POSITIVE/NEUTRAL/NEGATIVE/UNKNOWN',
    topics VARCHAR(512) DEFAULT NULL COMMENT '逗号分隔话题',
    entities VARCHAR(1024) DEFAULT NULL COMMENT '逗号分隔实体',
    importance TINYINT DEFAULT NULL COMMENT '1-5',
    summary VARCHAR(2048) DEFAULT NULL,
    llm_model VARCHAR(128) DEFAULT NULL,
    tagged_at DATETIME DEFAULT NULL,
    fetched_at DATETIME DEFAULT NULL COMMENT '采集时间（GMT）',
    clean_published_at DATETIME DEFAULT NULL COMMENT 'news.clean 投递成功时间',
    indexed_at DATETIME DEFAULT NULL COMMENT 'ES 索引成功时间',
    notified_at DATETIME DEFAULT NULL COMMENT '钉钉通知时间',
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/QUARANTINED/DUPLICATE',
    duplicate_of VARCHAR(64) DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_news_url_hash (url_hash),
    KEY idx_news_stock_pub (stock_code, pub_date_gmt),
    KEY idx_news_pub_gmt (pub_date_gmt),
    KEY idx_news_status_fetched (status, fetched_at),
    KEY idx_news_fetched (fetched_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS data_quality_result (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    article_id VARCHAR(64) NOT NULL,
    rule_code VARCHAR(64) NOT NULL,
    dimension VARCHAR(32) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    passed TINYINT(1) NOT NULL,
    field_name VARCHAR(64) DEFAULT NULL,
    message VARCHAR(512) DEFAULT NULL,
    evaluated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_article_rule (article_id, rule_code),
    KEY idx_quality_dimension (dimension, passed),
    KEY idx_quality_evaluated (evaluated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS es_reconcile_record (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    started_at DATETIME(3) NOT NULL,
    finished_at DATETIME(3) NOT NULL,
    duration_ms BIGINT NOT NULL,
    window_start DATETIME NOT NULL,
    window_end DATETIME NOT NULL,
    mysql_count BIGINT NOT NULL,
    es_count BIGINT NOT NULL,
    sampled_mysql INT NOT NULL,
    sampled_es INT NOT NULL,
    missing_in_es INT NOT NULL,
    extra_in_es INT NOT NULL,
    passed TINYINT(1) NOT NULL,
    detail JSON DEFAULT NULL,
    PRIMARY KEY (id),
    KEY idx_reconcile_started (started_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
