package com.yajing.auth;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 站点登录配置。密码必须通过服务器环境变量提供，空密码时站点不解锁。
 */
@Data
@ConfigurationProperties(prefix = "site.auth")
public class SiteAuthProperties {

    private String username = "admin";
    private String password = "";
}
