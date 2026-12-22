package com.yajing.news.search;

import co.elastic.clients.elasticsearch.indices.update_aliases.Action;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NewsIndexManagerTest {

    @Test
    void aliasSwitchUsesSeparateAddAndRemoveActions() {
        // 回归：ES Java Client 的 Action.Builder 一次只能选一种动作，
        // 把 add/remove 写在同一个 builder 上会覆盖 add，导致别名只被删除。
        List<Action> actions = NewsIndexManager.buildAliasSwitchActions(
                "stock_news_read", "stock_news_v2", List.of("stock_news_v1"));

        assertThat(actions).hasSize(2);
        assertThat(actions.get(0).isAdd()).isTrue();
        assertThat(actions.get(1).isRemove()).isTrue();
    }

    @Test
    void aliasSwitchWithOnlyTargetDoesNotRemoveTarget() {
        List<Action> actions = NewsIndexManager.buildAliasSwitchActions(
                "stock_news_read", "stock_news_v2", List.of("stock_news_v2"));

        assertThat(actions).hasSize(1);
        assertThat(actions.get(0).isAdd()).isTrue();
    }
}
