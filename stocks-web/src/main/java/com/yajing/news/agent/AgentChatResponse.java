package com.yajing.news.agent;

import java.util.List;

public record AgentChatResponse(
        String answer,
        List<Source> sources,
        int remaining,
        boolean limitReached,
        String model
) {

    public record Source(
            String title,
            String link,
            String source,
            String publishedAt
    ) {
    }
}
