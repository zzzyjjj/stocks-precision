package com.yajing.news.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.MgetResponse;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.mget.MultiGetResponseItem;
import co.elastic.clients.elasticsearch.core.get.GetResult;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yajing.entity.EsReconcileRecord;
import com.yajing.entity.USStockRss;
import com.yajing.mapper.EsReconcileRecordMapper;
import com.yajing.mapper.USStockRssMapper;
import com.yajing.news.config.NewsProperties;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * MySQL -> ES 对账：
 * 1) 比对时间窗口内 Active 数据的数量；
 * 2) MySQL 抽样 id 用 mget 检查是否已进入 ES（missing）；
 * 3) ES 抽样 id 回查 MySQL（extra）；
 * 4) 结果落库，供看板/告警查询。窗口按 fetched_at，早于 grace 的未索引数据才计入差异。
 */
@Service
@Slf4j
public class NewsReconcileService {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Resource
    private USStockRssMapper usStockRssMapper;

    @Resource
    private EsReconcileRecordMapper esReconcileRecordMapper;

    @Resource
    private ElasticsearchClient newsElasticsearchClient;

    @Resource
    private NewsProperties newsProperties;

    @Scheduled(cron = "${news.reconcile.cron:0 */10 * * * ?}")
    public void scheduledReconcile() {
        if (!newsProperties.getReconcile().isEnabled()) {
            return;
        }
        try {
            runReconcile();
        } catch (Exception e) {
            log.error("定时 MySQL↔ES 对账失败", e);
        }
    }

    public synchronized EsReconcileRecord runReconcile() throws Exception {
        LocalDateTime startedAt = LocalDateTime.now(ZoneOffset.UTC);
        NewsProperties.Reconcile config = newsProperties.getReconcile();
        int graceMinutes = Math.max(0, config.getGraceMinutes());
        LocalDateTime windowEnd = startedAt.minusMinutes(graceMinutes);
        LocalDateTime windowStart = windowEnd.minusHours(Math.max(1, config.getLookbackHours()));

        QueryWrapper<USStockRss> countWrapper = windowWrapper(windowStart, windowEnd);
        long mysqlCount = usStockRssMapper.selectCount(countWrapper);

        Query esQuery = Query.of(q -> q.bool(b -> {
            b.filter(f -> f.term(t -> t.field("status").value("ACTIVE")));
            b.filter(f -> f.range(r -> r.number(n -> n.field("fetchedAtMillis")
                    .gte((double) windowStart.toInstant(ZoneOffset.UTC).toEpochMilli())
                    .lt((double) windowEnd.toInstant(ZoneOffset.UTC).toEpochMilli()))));
            return b;
        }));
        long esCount = newsElasticsearchClient.count(c -> c
                .index(newsProperties.getSearch().getAlias())
                .query(esQuery)).count();

        int sampleSize = Math.max(1, config.getSampleSize());
        List<String> mysqlSampleIds = usStockRssMapper.selectList(
                        windowWrapper(windowStart, windowEnd)
                                .select("id")
                                .orderByDesc("fetched_at")
                                .last("LIMIT " + sampleSize))
                .stream().map(USStockRss::getId).toList();

        List<String> esSampleIds = sampleEsIds(esQuery, sampleSize);
        Set<String> esExistingIds = existingEsIds(mysqlSampleIds);
        List<String> missingInEs = mysqlSampleIds.stream()
                .filter(id -> !esExistingIds.contains(id)).toList();

        Set<String> mysqlExistingIds = new HashSet<>();
        if (!esSampleIds.isEmpty()) {
            mysqlExistingIds.addAll(usStockRssMapper.selectList(new QueryWrapper<USStockRss>()
                            .select("id")
                            .eq("status", "ACTIVE")
                            .in("id", esSampleIds))
                    .stream().map(USStockRss::getId).toList());
        }
        List<String> extraInEs = esSampleIds.stream()
                .filter(id -> !mysqlExistingIds.contains(id)).toList();

        EsReconcileRecord record = new EsReconcileRecord();
        record.setStartedAt(startedAt);
        record.setFinishedAt(LocalDateTime.now(ZoneOffset.UTC));
        record.setDurationMs(Duration.between(record.getStartedAt(), record.getFinishedAt()).toMillis());
        record.setWindowStart(windowStart);
        record.setWindowEnd(windowEnd);
        record.setMysqlCount(mysqlCount);
        record.setEsCount(esCount);
        record.setSampledMysql(mysqlSampleIds.size());
        record.setSampledEs(esSampleIds.size());
        record.setMissingInEs(missingInEs.size());
        record.setExtraInEs(extraInEs.size());
        record.setPassed(mysqlCount == esCount && missingInEs.isEmpty() && extraInEs.isEmpty());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("missingSampleIds", missingInEs);
        detail.put("extraSampleIds", extraInEs);
        detail.put("graceMinutes", graceMinutes);
        record.setDetail(objectMapper.writeValueAsString(detail));
        esReconcileRecordMapper.insert(record);
        log.info("MySQL↔ES 对账完成 passed={} mysql={} es={} missingSample={} extraSample={}",
                record.getPassed(), mysqlCount, esCount, missingInEs.size(), extraInEs.size());
        return record;
    }

    public EsReconcileRecord latest() {
        return esReconcileRecordMapper.selectOne(new QueryWrapper<EsReconcileRecord>()
                .orderByDesc("id").last("LIMIT 1"));
    }

    private QueryWrapper<USStockRss> windowWrapper(LocalDateTime start, LocalDateTime end) {
        return new QueryWrapper<USStockRss>()
                .eq("status", "ACTIVE")
                .ge("fetched_at", start)
                .lt("fetched_at", end);
    }

    private Set<String> existingEsIds(List<String> ids) throws Exception {
        if (ids.isEmpty()) {
            return Set.of();
        }
        MgetResponse<Object> response = newsElasticsearchClient.mget(m -> m
                .index(newsProperties.getSearch().getAlias())
                .ids(ids), Object.class);
        return foundIds(response.docs());
    }

    private Set<String> foundIds(List<MultiGetResponseItem<Object>> docs) {
        Set<String> found = new HashSet<>();
        for (MultiGetResponseItem<Object> item : docs) {
            if (!item.isResult()) {
                continue;
            }
            GetResult<Object> result = item.result();
            if (Boolean.TRUE.equals(result.found())) {
                found.add(result.id());
            }
        }
        return found;
    }

    private List<String> sampleEsIds(Query query, int sampleSize) throws Exception {
        SearchResponse<Object> response = newsElasticsearchClient.search(s -> s
                        .index(newsProperties.getSearch().getAlias())
                        .query(query)
                        .size(sampleSize)
                        .sort(so -> so.field(f -> f.field("fetchedAtMillis").order(SortOrder.Desc)))
                        .source(sc -> sc.fetch(false)),
                Object.class);
        return response.hits().hits().stream().map(Hit::id).collect(Collectors.toList());
    }
}
