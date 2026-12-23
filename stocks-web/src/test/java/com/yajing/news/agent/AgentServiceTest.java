package com.yajing.news.agent;

import com.yajing.news.search.NewsSearchResponse;
import com.yajing.news.search.NewsSearchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentServiceTest {

    @Mock
    private NewsSearchService newsSearchService;

    @Mock
    private AgentLlmClient llmClient;

    @Test
    void withoutLlmReturnsRetrievalFallbackAndSources() throws Exception {
        NewsSearchResponse.NewsHit hit = new NewsSearchResponse.NewsHit(
                "1", "NVDA", "NVDA title", null, "summary", "https://example.com/1",
                "yahoo", "NEUTRAL", List.of(), List.of(), 3, "rule-fallback-v1",
                "2026-12-22T00:00:00Z", "2026-12-22T00:00:00Z", Map.of());
        when(newsSearchService.search(any()))
                .thenReturn(new NewsSearchResponse(1, 3, null, 1, List.of(hit), Map.of()));
        when(llmClient.isConfigured()).thenReturn(false);

        AgentService service = new AgentService(newsSearchService, llmClient);
        AgentService.Answer answer = service.answer("NVDA 最近怎么样");

        assertThat(answer.text()).contains("智能问答模型暂未配置");
        assertThat(answer.sources()).hasSize(1);
        assertThat(answer.sources().get(0).link()).isEqualTo("https://example.com/1");
        assertThat(answer.model()).isEqualTo("unconfigured");
    }
}
