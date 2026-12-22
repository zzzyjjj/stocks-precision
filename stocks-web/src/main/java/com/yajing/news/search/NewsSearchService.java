package com.yajing.news.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregate;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.yajing.news.config.NewsProperties;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 检索服务。
 * - 全文检索走 must.multi_match（标题权重高于正文）
 * - stockCode / source / sentiment / topic / 时间范围全部放 filter context，不参与打分、可缓存
 * - 分页使用 search_after，按 publishedAtMillis + id 双字段排序，避免深分页
 * - 聚合用于来源/情绪/话题分布
 */
@Service
public class NewsSearchService {

    @Resource
    private ElasticsearchClient newsElasticsearchClient;

    @Resource
    private NewsProperties newsProperties;

    @Resource
    private NewsIndexManager newsIndexManager;

    public NewsSearchResponse search(NewsSearchQuery request) throws IOException {
        if (!newsIndexManager.isReady()) {
            // 允许 ES 晚于应用启动，首次检索前自动补建索引/别名。
            newsIndexManager.ensureReady();
        }
        int pageSize = request.getPageSize() == null ? 20 : request.getPageSize();
        pageSize = Math.max(1, Math.min(pageSize, newsProperties.getSearch().getMaxPageSize()));
        SearchCursor cursor = StringUtils.isBlank(request.getCursor())
                ? null : SearchCursor.decode(request.getCursor());

        List<Query> filters = buildFilters(request);
        Query query = buildQuery(request, filters);

        SearchRequest.Builder builder = new SearchRequest.Builder()
                .index(newsProperties.getSearch().getAlias())
                .query(query)
                // 多取一条用于判断是否存在下一页，避免返回无效 cursor。
                .size(pageSize + 1)
                .trackTotalHits(t -> t.enabled(true))
                .sort(sortByTimeAndId())
                .aggregations("sources", a -> a.terms(t -> t.field("source").size(10)))
                .aggregations("sentiments", a -> a.terms(t -> t.field("sentiment").size(10)))
                .aggregations("topics", a -> a.terms(t -> t.field("topics").size(10)))
                .aggregations("stockCodes", a -> a.terms(t -> t.field("stockCode").size(10)));
        if (cursor != null) {
            builder.searchAfter(List.of(
                    FieldValue.of(cursor.publishedAtMillis()),
                    FieldValue.of(cursor.id())));
        }
        if (StringUtils.isNotBlank(request.getQ())) {
            builder.highlight(h -> h
                    .preTags("<em>").postTags("</em>")
                    .fields("title", f -> f.numberOfFragments(0))
                    .fields("titleZh", f -> f.numberOfFragments(0))
                    .fields("summary", f -> f.numberOfFragments(2).fragmentSize(150))
                    .fields("content", f -> f.numberOfFragments(2).fragmentSize(150)));
        }

        SearchResponse<NewsDocument> response =
                newsElasticsearchClient.search(builder.build(), NewsDocument.class);
        List<Hit<NewsDocument>> allHits = response.hits().hits();
        boolean hasMore = allHits.size() > pageSize;
        List<Hit<NewsDocument>> pageHits = hasMore ? allHits.subList(0, pageSize) : allHits;
        List<NewsSearchResponse.NewsHit> items = pageHits.stream().map(this::toHit).toList();

        String nextCursor = null;
        if (hasMore && !pageHits.isEmpty()) {
            NewsDocument last = pageHits.get(pageHits.size() - 1).source();
            if (last != null) {
                nextCursor = new SearchCursor(last.getPublishedAtMillis(), last.getId()).encode();
            }
        }
        long total = response.hits().total() == null
                ? allHits.size() : response.hits().total().value();
        return new NewsSearchResponse(total, pageSize, nextCursor, response.took(),
                items, readAggregations(response));
    }

    private List<SortOptions> sortByTimeAndId() {
        List<SortOptions> sorts = new ArrayList<>();
        sorts.add(SortOptions.of(s -> s.field(f -> f.field("publishedAtMillis").order(SortOrder.Desc))));
        sorts.add(SortOptions.of(s -> s.field(f -> f.field("id").order(SortOrder.Asc))));
        return sorts;
    }

    private Query buildQuery(NewsSearchQuery request, List<Query> filters) {
        if (StringUtils.isBlank(request.getQ())) {
            if (filters.isEmpty()) {
                return Query.of(q -> q.matchAll(m -> m));
            }
            return Query.of(q -> q.bool(b -> {
                for (Query filter : filters) {
                    b.filter(filter);
                }
                return b;
            }));
        }
        return Query.of(q -> q.bool(b -> {
            b.must(m -> m.multiMatch(mm -> mm
                    .query(request.getQ().trim())
                    .fields("title^3", "titleZh^2", "summary^1.5", "content")
                    .type(TextQueryType.BestFields)
                    .operator(Operator.And)));
            for (Query filter : filters) {
                b.filter(filter);
            }
            return b;
        }));
    }

    private List<Query> buildFilters(NewsSearchQuery request) {
        List<Query> filters = new ArrayList<>();
        addTerm(filters, "stockCode", request.getStockCode());
        addTerm(filters, "source", request.getSource());
        addTerm(filters, "sentiment", request.getSentiment());
        addTerm(filters, "topics", request.getTopic());
        if (request.getPublishedAfterMillis() != null || request.getPublishedBeforeMillis() != null) {
            filters.add(Query.of(q -> q.range(r -> r.number(n -> {
                n.field("publishedAtMillis");
                if (request.getPublishedAfterMillis() != null) {
                    n.gte(request.getPublishedAfterMillis().doubleValue());
                }
                if (request.getPublishedBeforeMillis() != null) {
                    n.lt(request.getPublishedBeforeMillis().doubleValue());
                }
                return n;
            }))));
        }
        return filters;
    }

    private void addTerm(List<Query> filters, String field, String value) {
        if (StringUtils.isNotBlank(value)) {
            filters.add(Query.of(q -> q.term(t -> t.field(field).value(value.trim()))));
        }
    }

    private Map<String, List<NewsSearchResponse.Bucket>> readAggregations(SearchResponse<NewsDocument> response) {
        Map<String, List<NewsSearchResponse.Bucket>> result = new LinkedHashMap<>();
        for (String name : List.of("sources", "sentiments", "topics", "stockCodes")) {
            List<NewsSearchResponse.Bucket> buckets = new ArrayList<>();
            Aggregate aggregate = response.aggregations() == null ? null : response.aggregations().get(name);
            if (aggregate != null && aggregate.isSterms()) {
                aggregate.sterms().buckets().array().forEach(b -> buckets.add(
                        new NewsSearchResponse.Bucket(b.key().stringValue(), b.docCount())));
            }
            result.put(name, buckets);
        }
        return result;
    }

    private NewsSearchResponse.NewsHit toHit(Hit<NewsDocument> hit) {
        NewsDocument doc = hit.source();
        String publishedAt = doc == null || doc.getPublishedAt() == null
                ? (doc == null ? null : Instant.ofEpochMilli(doc.getPublishedAtMillis()).toString())
                : doc.getPublishedAt();
        String fetchedAt = doc == null || doc.getFetchedAt() == null
                ? (doc == null ? null : Instant.ofEpochMilli(doc.getFetchedAtMillis()).toString())
                : doc.getFetchedAt();
        return new NewsSearchResponse.NewsHit(
                hit.id(),
                doc == null ? null : doc.getStockCode(),
                doc == null ? null : doc.getTitle(),
                doc == null ? null : doc.getTitleZh(),
                doc == null ? null : doc.getSummary(),
                doc == null ? null : doc.getLink(),
                doc == null ? null : doc.getSource(),
                doc == null ? null : doc.getSentiment(),
                doc == null ? List.of() : doc.getTopics(),
                doc == null ? List.of() : doc.getEntities(),
                doc == null ? null : doc.getImportance(),
                doc == null ? null : doc.getLlmModel(),
                publishedAt,
                fetchedAt,
                hit.highlight());
    }
}
