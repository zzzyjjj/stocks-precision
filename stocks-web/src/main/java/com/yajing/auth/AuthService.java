package com.yajing.auth;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 单账号登录校验。故意不保存明文密码到代码或日志，凭据只来自服务器环境变量。
 */
@Service
public class AuthService {

    public static final String SESSION_USER = "siteAuthUser";

    private final SiteAuthProperties properties;

    public AuthService(SiteAuthProperties properties) {
        this.properties = properties;
    }

    public boolean isConfigured() {
        return StringUtils.hasText(properties.getUsername())
                && StringUtils.hasText(properties.getPassword());
    }

    public boolean authenticate(String username, String password) {
        if (!isConfigured() || username == null || password == null) {
            return false;
        }
        boolean userMatches = constantTimeEquals(properties.getUsername(), username.trim());
        boolean passwordMatches = constantTimeEquals(properties.getPassword(), password);
        return userMatches & passwordMatches;
    }

    private boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }
}
