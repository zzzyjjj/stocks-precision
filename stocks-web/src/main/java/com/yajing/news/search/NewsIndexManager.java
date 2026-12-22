package com.yajing.news.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.indices.GetAliasResponse;
import co.elastic.clients.elasticsearch.indices.update_aliases.Action;
import com.yajing.news.config.NewsProperties;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.RestClient;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ResourceLoader;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 索引生命周期：初始索引 stock_news_v1 -> 读别名 stock_news_read。
 * 新增字段/修改分词时创建 v2，回填完成后原子切换别名，读流量无感。
 */
@Component
@Slf4j
public class NewsIndexManager {

    private static final String MAPPING_LOCATION = "classpath:elasticsearch/stock-news-index.json";

    @Resource
    private RestClient newsElasticsearchRestClient;

    @Resource
    private ElasticsearchClient newsElasticsearchClient;

    @Resource
    private NewsProperties newsProperties;

    @Resource
    private ResourceLoader resourceLoader;

    private final AtomicReference<String> writeIndex = new AtomicReference<>();
    private final AtomicBoolean ready = new AtomicBoolean(false);

    @EventListener(ApplicationReadyEvent.class)
    public void ensureOnStartup() {
        ensureReadyQuietly();
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 30_000)
    public void retryUntilReady() {
        if (!ready.get()) {
            ensureReadyQuietly();
        }
    }

    private void ensureReadyQuietly() {
        try {
            ensureReady();
        } catch (Exception e) {
            // 中间件未启动时不阻止应用启动；索引写入/检索前会再次尝试。
            log.error("Elasticsearch 索引初始化失败，请确认 ES/IK 插件已启动: {}", e.getMessage());
        }
    }

    public void ensureReady() throws IOException {
        String alias = newsProperties.getSearch().getAlias();
        if (writeIndex.get() == null) {
            // 重启后优先跟随别名指向的索引，避免管理端切到 v2 后重启又回到 v1。
            List<String> aliasTargets = aliasIndices(alias);
            writeIndex.set(aliasTargets.isEmpty()
                    ? newsProperties.getSearch().getIndex() : aliasTargets.get(0));
        }
        String target = currentWriteIndex();
        ensureIndex(target);
        ensureAlias(target);
        ready.set(true);
    }

    public boolean isReady() {
        return ready.get();
    }

    public String currentWriteIndex() {
        String configured = newsProperties.getSearch().getIndex();
        return writeIndex.updateAndGet(existing -> existing == null ? configured : existing);
    }

    public void ensureIndex(String index) throws IOException {
        if (newsElasticsearchClient.indices().exists(e -> e.index(index)).value()) {
            return;
        }
        String body;
        try (InputStream input = resourceLoader.getResource(MAPPING_LOCATION).getInputStream()) {
            body = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        Request request = new Request("PUT", "/" + index);
        request.setJsonEntity(body);
        try {
            newsElasticsearchRestClient.performRequest(request);
            log.info("已创建 Elasticsearch 索引 {}", index);
        } catch (org.elasticsearch.client.ResponseException e) {
            // 并发启动时可能被其他实例抢先创建；若索引仍不存在则映射/分词插件有问题，必须抛出。
            if (newsElasticsearchClient.indices().exists(ex -> ex.index(index)).value()) {
                log.info("索引已被其他实例创建 {}", index);
            } else {
                throw e;
            }
        }
    }

    /**
     * 别名不存在则创建；已存在且指向旧索引时，原子切换到目标索引。
     */
    public void ensureAlias(String targetIndex) throws IOException {
        String alias = newsProperties.getSearch().getAlias();
        List<String> currentIndices = aliasIndices(alias);
        if (currentIndices.size() == 1 && currentIndices.contains(targetIndex)) {
            return;
        }
        // 注意：一个 Action.Builder 只能表达 add / remove 中的一种动作。
        // 若在同一 builder 上先 add 再 remove，后者会覆盖前者，结果只删别名不建新别名。
        // 因此这里显式构造多条 Action，一次性原子提交。
        List<Action> actions = buildAliasSwitchActions(alias, targetIndex, currentIndices);
        newsElasticsearchClient.indices().updateAliases(u -> u.actions(actions));
        writeIndex.set(targetIndex);
        log.info("Elasticsearch 别名 {} 已切换到 {}", alias, targetIndex);
    }

    /**
     * 独立成包级方法便于单测：必须返回一条 add 和多条 remove，不能把 add/remove 塞进同一个 Action。
     */
    static List<Action> buildAliasSwitchActions(String alias, String targetIndex, List<String> currentIndices) {
        List<Action> actions = new ArrayList<>();
        actions.add(Action.of(action -> action.add(add -> add.index(targetIndex).alias(alias))));
        for (String oldIndex : currentIndices) {
            if (!oldIndex.equals(targetIndex)) {
                actions.add(Action.of(action ->
                        action.remove(remove -> remove.index(oldIndex).alias(alias))));
            }
        }
        return actions;
    }

    private List<String> aliasIndices(String alias) throws IOException {
        if (!newsElasticsearchClient.indices().existsAlias(e -> e.name(alias)).value()) {
            return List.of();
        }
        GetAliasResponse response = newsElasticsearchClient.indices().getAlias(g -> g.name(alias));
        return new ArrayList<>(response.result().keySet());
    }
}
