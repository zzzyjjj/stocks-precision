package com.yajing.news.search;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * search_after 游标。只编码排序键，不传 from，避免深分页在协调节点堆积。
 */
public record SearchCursor(long publishedAtMillis, String id) {

    public String encode() {
        String raw = publishedAtMillis + "|" + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static SearchCursor decode(String token) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            int separator = raw.indexOf('|');
            if (separator <= 0 || separator == raw.length() - 1) {
                throw new IllegalArgumentException("游标格式不正确");
            }
            long millis = Long.parseLong(raw.substring(0, separator));
            String id = raw.substring(separator + 1);
            return new SearchCursor(millis, id);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("游标已失效或格式不正确");
        }
    }
}
