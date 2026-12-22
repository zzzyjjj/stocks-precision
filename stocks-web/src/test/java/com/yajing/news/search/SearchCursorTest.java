package com.yajing.news.search;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SearchCursorTest {

    @Test
    void roundTripsMillisAndId() {
        SearchCursor cursor = new SearchCursor(1797868800000L, "2039333140164317185");
        SearchCursor decoded = SearchCursor.decode(cursor.encode());
        assertThat(decoded).isEqualTo(cursor);
    }

    @Test
    void rejectsMalformedTokens() {
        assertThatThrownBy(() -> SearchCursor.decode("not-base64")).isInstanceOf(IllegalArgumentException.class);
        String withoutSeparator = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("abc".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> SearchCursor.decode(withoutSeparator))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
