package com.yajing.news.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yajing.news.config.NewsProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 调用 OpenAI-compatible /chat/completions。站内问答使用独立的 AGENT_LLM_* 配置，
 * 避免只配置问答模型时顺带开启全量文章的 LLM 打标成本。
 */
@Component
public class AgentLlmClient {

    private static final int MAX_TOKENS = 700;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final NewsProperties newsProperties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();

    public AgentLlmClient(NewsProperties newsProperties) {
        this.newsProperties = newsProperties;
    }

    public boolean isConfigured() {
        NewsProperties.Agent agent = newsProperties.getAgent();
        return StringUtils.hasText(agent.getBaseUrl())
                && StringUtils.hasText(agent.getApiKey())
                && StringUtils.hasText(agent.getModel());
    }

    public String model() {
        return newsProperties.getAgent().getModel().trim();
    }

    public String complete(String systemPrompt, String userPrompt) throws IOException, InterruptedException {
        if (!isConfigured()) {
            throw new IllegalStateException("Agent LLM 未配置");
        }
        NewsProperties.Agent agent = newsProperties.getAgent();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", agent.getModel().trim());
        payload.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));
        payload.put("temperature", 0.2);
        payload.put("max_tokens", MAX_TOKENS);

        String body = objectMapper.writeValueAsString(payload);
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint(agent.getBaseUrl())))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + agent.getApiKey().trim())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(
                request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("LLM HTTP " + response.statusCode());
        }
        JsonNode root = objectMapper.readTree(response.body());
        String answer = root.path("choices").path(0).path("message").path("content").asText("").trim();
        if (answer.isEmpty()) {
            String error = root.path("error").path("message").asText("");
            throw new IOException("LLM 返回为空" + (error.isBlank() ? "" : ": " + error));
        }
        return answer;
    }

    private String endpoint(String baseUrl) {
        String base = baseUrl.trim().replaceAll("/+$", "");
        return base.endsWith("/chat/completions") ? base : base + "/chat/completions";
    }
}
