package com.yajing.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthServiceTest {

    @Test
    void authenticatesOnlyConfiguredCredentials() {
        SiteAuthProperties properties = new SiteAuthProperties();
        properties.setUsername("admin");
        properties.setPassword("secret");
        AuthService service = new AuthService(properties);

        assertThat(service.isConfigured()).isTrue();
        assertThat(service.authenticate("admin", "secret")).isTrue();
        assertThat(service.authenticate(" admin ", "secret")).isTrue();
        assertThat(service.authenticate("admin", "wrong")).isFalse();
        assertThat(service.authenticate("root", "secret")).isFalse();
        assertThat(service.authenticate(null, "secret")).isFalse();
    }

    @Test
    void unconfiguredPasswordRejectsAllLogins() {
        SiteAuthProperties properties = new SiteAuthProperties();
        properties.setUsername("admin");
        properties.setPassword("");
        AuthService service = new AuthService(properties);

        assertThat(service.isConfigured()).isFalse();
        assertThat(service.authenticate("admin", "secret")).isFalse();
    }
}
