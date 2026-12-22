package com.yajing.service.impl;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RssServiceImplFeedSpecTest {

    @Test
    void parsesLegacySingleSource() {
        assertThat(RssServiceImpl.parseFeedSpecs("https://www.stocktitan.net/rss"))
                .containsExactly(new RssServiceImpl.FeedSpec(null, "https://www.stocktitan.net/rss"));
    }

    @Test
    void parsesSymbolPrefixedSourcesAndIgnoresBlankSegments() {
        assertThat(RssServiceImpl.parseFeedSpecs(
                " aapl | https://feeds.example.com/rss?s=AAPL&lang=en ; ; msft|https://feeds.example.com/rss?s=MSFT "))
                .containsExactly(
                        new RssServiceImpl.FeedSpec("AAPL", "https://feeds.example.com/rss?s=AAPL&lang=en"),
                        new RssServiceImpl.FeedSpec("MSFT", "https://feeds.example.com/rss?s=MSFT"));
    }

    @Test
    void keepsStockTitanSuffixParsing() {
        String title = "Acme Announces Record Revenue | ACME Stock News";
        assertThat(RssServiceImpl.extractStockTitle(title)).isEqualTo("Acme Announces Record Revenue");
        assertThat(RssServiceImpl.extractStockCode(title)).isEqualTo("ACME");
    }

    @Test
    void nonStockTitanTitleKeepsPipeAndDoesNotInventStockCode() {
        String title = "Apple beats estimates | Reuters";
        assertThat(RssServiceImpl.extractStockTitle(title)).isEqualTo(title);
        assertThat(RssServiceImpl.extractStockCode(title)).isEmpty();
    }
}
