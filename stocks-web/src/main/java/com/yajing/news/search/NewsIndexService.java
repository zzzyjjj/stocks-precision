package com.yajing.news.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.yajing.entity.USStockRss;
import com.yajing.mapper.USStockRssMapper;
import com.yajing.news.config.NewsProperties;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * 单条 upsert 服务实时消费；reindex 服务用于版本升级时批量回填并切换别名。
 */
@Service
@Slf4j
public class NewsIndexService {

    @Resource
    private ElasticsearchClient newsElasticsearchClient;

    @Resource
    private NewsIndexManager newsIndexManager;

    @Resource
    private USStockRssMapper usStockRssMapper;

    @Resource
    private NewsProperties newsProperties;

    public void upsert(USStockRss article) throws IOException {
        if (!newsIndexManager.isReady()) {
            newsIndexManager.ensureReady();
        }
        NewsDocument document = NewsDocuments.from(article, System.currentTimeMillis());
        newsElasticsearchClient.index(i -> i
                .index(newsIndexManager.currentWriteIndex())
                .id(article.getId())
                .document(document));
    }

    /**
     * 批量回填 Active 文章到目标索引，成功后切换 alias。
     * 失败时保留别名指向旧索引，不会造成检索中断。
     */
    public ReindexResult reindexAll(String targetIndex) throws IOException {
        String target = targetIndex == null || targetIndex.isBlank()
                ? newsIndexManager.currentWriteIndex()
                : targetIndex.trim();
        newsIndexManager.ensureIndex(target);
        List<USStockRss> articles = usStockRssMapper.selectList(new QueryWrapper<USStockRss>()
                .eq("status", "ACTIVE")
                .orderByAsc("id"));
        int total = 0;
        int batchSize = Math.max(1, newsProperties.getSearch().getReindexBatchSize());
        for (int start = 0; start < articles.size(); start += batchSize) {
            List<USStockRss> batch = articles.subList(start, Math.min(start + batchSize, articles.size()));
            List<BulkOperation> operations = new ArrayList<>();
            for (USStockRss article : batch) {
                NewsDocument document = NewsDocuments.from(article, System.currentTimeMillis());
                operations.add(BulkOperation.of(op -> op.index(
                        idx -> idx.index(target).id(article.getId()).document(document))));
            }
            BulkResponse response = newsElasticsearchClient.bulk(b -> b.operations(operations));
            if (response.errors()) {
                List<String> errors = new ArrayList<>();
                for (BulkResponseItem item : response.items()) {
                    if (item.error() != null) {
                        errors.add(item.id() + ": " + item.error().reason());
                    }
                }
                throw new IllegalStateException("ES bulk 回填存在失败项: " + errors);
            }
            total += batch.size();
        }
        newsIndexManager.ensureAlias(target);
        usStockRssMapper.update(null, new UpdateWrapper<USStockRss>()
                .eq("status", "ACTIVE")
                .isNull("indexed_at")
                .set("indexed_at", LocalDateTime.now(ZoneOffset.UTC)));
        log.info("ES 批量回填完成 target={} articles={}", target, total);
        return new ReindexResult(target, total);
    }

    public record ReindexResult(String targetIndex, int indexed) {
    }
}
