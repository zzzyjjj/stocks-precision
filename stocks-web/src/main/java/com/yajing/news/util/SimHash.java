package com.yajing.news.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 64 位 SimHash，用于标题近似去重。
 * 英文按单词、中文按单字/二元组切分，降低标题翻译或来源改写造成的重复漏检。
 */
public final class SimHash {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[a-z0-9]+|[\\u4e00-\\u9fff]+");
    private static final Pattern CJK_PATTERN = Pattern.compile("[\\u4e00-\\u9fff]");

    private SimHash() {
    }

    public static long compute(String text) {
        int[] vector = new int[64];
        for (String token : tokens(text)) {
            long hash = fnv1a64(token);
            for (int bit = 0; bit < 64; bit++) {
                vector[bit] += ((hash >>> bit) & 1L) == 1L ? 1 : -1;
            }
        }
        long fingerprint = 0L;
        for (int bit = 0; bit < 64; bit++) {
            if (vector[bit] >= 0) {
                fingerprint |= (1L << bit);
            }
        }
        return fingerprint;
    }

    public static String toHex(long value) {
        return String.format("%016x", value);
    }

    public static long fromHex(String hex) {
        if (hex == null || hex.isBlank()) {
            throw new IllegalArgumentException("simhash 不能为空");
        }
        String normalized = hex.trim();
        if (!normalized.matches("[0-9a-fA-F]{1,16}")) {
            throw new IllegalArgumentException("simhash 必须是 1-16 位十六进制");
        }
        if (normalized.length() > 1) {
            return Long.parseUnsignedLong(normalized, 16);
        }
        return Long.parseLong(normalized, 16);
    }

    public static String hex(String text) {
        return toHex(compute(text));
    }

    public static int hamming(long a, long b) {
        return Long.bitCount(a ^ b);
    }

    private static Iterable<String> tokens(String text) {
        String normalized = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        Matcher matcher = TOKEN_PATTERN.matcher(normalized);
        java.util.List<String> result = new java.util.ArrayList<>();
        while (matcher.find()) {
            String token = matcher.group();
            if (CJK_PATTERN.matcher(token).find()) {
                for (int i = 0; i < token.length(); i++) {
                    result.add(token.substring(i, i + 1));
                }
                for (int i = 0; i + 1 < token.length(); i++) {
                    result.add(token.substring(i, i + 2));
                }
            } else if (token.length() >= 2) {
                result.add(token);
            }
        }
        return result;
    }

    private static long fnv1a64(String value) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < value.length(); i++) {
            hash ^= value.charAt(i);
            hash *= 0x100000001b3L;
        }
        return hash;
    }
}
