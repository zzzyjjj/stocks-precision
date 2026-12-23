package com.yajing.news.agent;

import com.sun.net.httpserver.HttpServer;
import com.yajing.news.config.NewsProperties;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AgentLlmClientTest {

    @Test
    void callsOpenAiCompatibleChatCompletionsEndpoint() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"choices\":[{\"message\":{\"content\":\"  hello  \"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(response);
            }
        });
        server.start();
        try {
            NewsProperties properties = new NewsProperties();
            properties.getAgent().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            properties.getAgent().setApiKey("test-key");
            properties.getAgent().setModel("test-model");
            AgentLlmClient client = new AgentLlmClient(properties);

            String answer = client.complete("system prompt", "user question");

            assertThat(client.isConfigured()).isTrue();
            assertThat(answer).isEqualTo("hello");
            assertThat(authorization.get()).isEqualTo("Bearer test-key");
            assertThat(requestBody.get())
                    .contains("\"model\":\"test-model\"")
                    .contains("\"role\":\"system\"")
                    .contains("\"content\":\"user question\"");
        } finally {
            server.stop(0);
        }
    }
}
