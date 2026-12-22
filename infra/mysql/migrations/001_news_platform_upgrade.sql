-- 存量库一次性升级：从旧版 us_stock_rss 升级到资讯精准性平台。
-- 运行前请备份：
--   mysqldump -h127.0.0.1 -uroot -p stocks us_stock_rss > backup_us_stock_rss.sql
-- 脚本不会删除历史行；重复行标记为 DUPLICATE，缺链接行标记为 QUARANTINED，
-- 只有归一化 URL 唯一的主记录保留 url_hash，之后新数据由唯一索引兜底。
USE stocks;

ALTER TABLE us_stock_rss
    ADD COLUMN source VARCHAR(64) NOT NULL DEFAULT 'stocktitan',
    ADD COLUMN url_hash CHAR(64) DEFAULT NULL,
    ADD COLUMN simhash CHAR(16) DEFAULT NULL,
    ADD COLUMN content_hash CHAR(64) DEFAULT NULL,
    ADD COLUMN content LONGTEXT DEFAULT NULL,
    ADD COLUMN sentiment VARCHAR(16) DEFAULT NULL,
    ADD COLUMN topics VARCHAR(512) DEFAULT NULL,
    ADD COLUMN entities VARCHAR(1024) DEFAULT NULL,
    ADD COLUMN importance TINYINT DEFAULT NULL,
    ADD COLUMN summary VARCHAR(2048) DEFAULT NULL,
    ADD COLUMN llm_model VARCHAR(128) DEFAULT NULL,
    ADD COLUMN tagged_at DATETIME DEFAULT NULL,
    ADD COLUMN fetched_at DATETIME DEFAULT NULL,
    ADD COLUMN clean_published_at DATETIME DEFAULT NULL,
    ADD COLUMN indexed_at DATETIME DEFAULT NULL,
    ADD COLUMN notified_at DATETIME DEFAULT NULL,
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN duplicate_of VARCHAR(64) DEFAULT NULL;

ALTER TABLE us_stock_rss
    MODIFY COLUMN tags VARCHAR(1024) DEFAULT NULL;

UPDATE us_stock_rss
SET fetched_at = pub_date_gmt
WHERE fetched_at IS NULL;

UPDATE us_stock_rss
SET status = 'QUARANTINED'
WHERE link IS NULL OR TRIM(link) = '';

-- 同一 URL 取最早一条作为主记录；其余记录保留，但不再占用唯一键。
CREATE TEMPORARY TABLE tmp_news_url_keep AS
SELECT SHA2(TRIM(link), 256) AS url_hash, MIN(id) AS keep_id
FROM us_stock_rss
WHERE link IS NOT NULL AND TRIM(link) <> ''
GROUP BY SHA2(TRIM(link), 256);

UPDATE us_stock_rss r
LEFT JOIN tmp_news_url_keep k ON SHA2(TRIM(r.link), 256) = k.url_hash
SET r.duplicate_of = CASE
        WHEN k.keep_id IS NOT NULL AND r.id <> k.keep_id THEN k.keep_id ELSE NULL END,
    r.status = CASE
        WHEN k.keep_id IS NOT NULL AND r.id <> k.keep_id THEN 'DUPLICATE'
        WHEN k.keep_id IS NOT NULL AND r.id = k.keep_id THEN 'ACTIVE'
        ELSE r.status END,
    r.url_hash = CASE
        WHEN k.keep_id IS NOT NULL AND r.id = k.keep_id THEN k.url_hash ELSE NULL END
WHERE r.link IS NOT NULL AND TRIM(r.link) <> '';

DROP TEMPORARY TABLE tmp_news_url_keep;

ALTER TABLE us_stock_rss
    ADD UNIQUE KEY uk_news_url_hash (url_hash),
    ADD KEY idx_news_stock_pub (stock_code, pub_date_gmt),
    ADD KEY idx_news_pub_gmt (pub_date_gmt),
    ADD KEY idx_news_status_fetched (status, fetched_at),
    ADD KEY idx_news_fetched (fetched_at);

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
