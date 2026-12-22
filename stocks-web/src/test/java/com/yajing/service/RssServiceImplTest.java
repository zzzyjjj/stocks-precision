package com.yajing.service;

import com.rometools.rome.feed.synd.SyndEntry;
import com.sun.net.httpserver.HttpServer;
import com.yajing.service.impl.RssServiceImpl;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class RssServiceImplTest {

    @Test
    void decompressesGzipRssBeforeParsing() throws Exception {
        byte[] compressed = gzip(rssXml());
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/rss", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/rss+xml; charset=utf-8");
            exchange.getResponseHeaders().add("Content-Encoding", "gzip");
            exchange.sendResponseHeaders(200, compressed.length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(compressed);
            }
        });
        server.setExecutor(Executors.newSingleThreadExecutor());
        server.start();
        try {
            RssServiceImpl service = new RssServiceImpl();
            List<SyndEntry> entries = service.fetchRssReed(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/rss");
            assertThat(entries).hasSize(1);
            assertThat(entries.get(0).getTitle()).contains("Acme");
        } finally {
            server.stop(0);
        }
    }

    private byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private String rssXml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <rss version="2.0">
                  <channel>
                    <title>StockTitan</title>
                    <link>https://www.stocktitan.net/</link>
                    <description>test</description>
                    <item>
                      <title>Acme Announces Record Revenue | ACME Stock News</title>
                      <link>https://www.stocktitan.net/news/ACME/acme-announces-record-revenue.html</link>
                      <pubDate>Tue, 22 Dec 2026 06:00:00 GMT</pubDate>
                    </item>
                  </channel>
                </rss>
                """;
    }
}
