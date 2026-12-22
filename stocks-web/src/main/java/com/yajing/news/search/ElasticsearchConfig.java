package com.yajing.news.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yajing.news.config.NewsProperties;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;

/**
 * 使用 Elasticsearch 8.15 官方 Java Client；检索 API 直接基于 typed client，
 * 不依赖 Spring Data Elasticsearch，以便显式控制 search_after / filter / aggregation。
 */
@Configuration
public class ElasticsearchConfig {

    @Bean(destroyMethod = "close")
    public RestClient newsElasticsearchRestClient(NewsProperties properties) {
        HttpHost[] hosts = Arrays.stream(properties.getSearch().getUris().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(HttpHost::create)
                .toArray(HttpHost[]::new);
        RestClientBuilder builder = RestClient.builder(hosts);
        builder.setRequestConfigCallback(config -> config
                .setConnectTimeout(properties.getSearch().getConnectTimeoutMs())
                .setSocketTimeout(properties.getSearch().getRequestTimeoutMs()));
        return builder.build();
    }

    @Bean(destroyMethod = "close")
    public ElasticsearchTransport newsElasticsearchTransport(RestClient newsElasticsearchRestClient) {
        return new RestClientTransport(newsElasticsearchRestClient, new JacksonJsonpMapper(new ObjectMapper()));
    }

    @Bean
    public ElasticsearchClient newsElasticsearchClient(ElasticsearchTransport newsElasticsearchTransport) {
        return new ElasticsearchClient(newsElasticsearchTransport);
    }
}
