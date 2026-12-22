package com.yajing.news.util;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * URL 归一化 + SHA-256。归一化结果作为幂等键的来源：
 * 去掉 fragment、utm 等跟踪参数、默认端口，统一 scheme/host 大小写并排序 query。
 * 不做 path 小写化，避免合并路径大小写敏感的不同资源。
 */
public final class UrlNormalizer {

    private static final Set<String> TRACKING_PARAMS = Set.of(
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
            "fbclid", "gclid", "mc_cid", "mc_eid", "spm", "ref"
    );

    private UrlNormalizer() {
    }

    public static String normalize(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("URL 不能为空");
        }
        URI uri;
        try {
            uri = new URI(rawUrl.trim());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("URL 格式不合法", e);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException("仅支持 http/https URL");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("URL 缺少 host");
        }
        host = host.toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        boolean defaultPort = port == -1 || ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);

        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) {
            path = "/";
        } else if (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        String query = normalizeQuery(uri.getRawQuery());

        StringBuilder result = new StringBuilder();
        result.append(scheme).append("://").append(host);
        if (!defaultPort) {
            result.append(':').append(port);
        }
        result.append(path);
        if (query != null && !query.isEmpty()) {
            result.append('?').append(query);
        }
        return result.toString();
    }

    private static String normalizeQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        List<String> pairs = new ArrayList<>();
        for (String pair : rawQuery.split("&")) {
            if (pair.isBlank()) {
                continue;
            }
            String key = pair;
            int idx = pair.indexOf('=');
            if (idx >= 0) {
                key = pair.substring(0, idx);
            }
            if (TRACKING_PARAMS.contains(key.toLowerCase(Locale.ROOT))) {
                continue;
            }
            pairs.add(pair);
        }
        pairs.sort(Comparator.naturalOrder());
        return String.join("&", pairs);
    }

    public static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 不支持 SHA-256", e);
        }
    }

    public static String hash(String rawUrl) {
        return sha256(normalize(rawUrl));
    }

    public static String hashOrNull(String rawUrl) {
        try {
            return hash(rawUrl);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
