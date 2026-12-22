package com.yajing.news.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UrlNormalizerTest {

    @Test
    void normalizesSchemeHostPortPathQueryAndFragment() {
        String normalized = UrlNormalizer.normalize(
                "HTTPS://WWW.Example.COM:443/news/1/?utm_source=x&b=2&a=1&fbclid=abc#section");
        assertThat(normalized).isEqualTo("https://www.example.com/news/1?a=1&b=2");
    }

    @Test
    void stripsTrailingSlashExceptRoot() {
        assertThat(UrlNormalizer.normalize("https://example.com/")).isEqualTo("https://example.com/");
        assertThat(UrlNormalizer.normalize("https://example.com/path/")).isEqualTo("https://example.com/path");
    }

    @Test
    void equivalentTrackingUrlsProduceSameHash() {
        String first = UrlNormalizer.hash("https://example.com/news?utm_source=a&id=2");
        String second = UrlNormalizer.hash("https://example.com/news?id=2&utm_medium=b&utm_source=c");
        assertThat(first).isEqualTo(second).hasSize(64);
    }

    @Test
    void rejectsInvalidUrls() {
        assertThatThrownBy(() -> UrlNormalizer.normalize("not a url")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UrlNormalizer.normalize("ftp://example.com/a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> UrlNormalizer.normalize("")).isInstanceOf(IllegalArgumentException.class);
    }
}
