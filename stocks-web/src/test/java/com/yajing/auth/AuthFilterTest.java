package com.yajing.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class AuthFilterTest {

    private final AuthFilter filter = new AuthFilter();

    @Test
    void anonymousPageRedirectsToLoginWithNext() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/dashboard.html");
        request.setQueryString("tab=quality");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean();

        filter.doFilter(request, response, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getRedirectedUrl())
                .isEqualTo("/login.html?next=%2Fdashboard.html%3Ftab%3Dquality");
    }

    @Test
    void anonymousApiReturnsUnauthorizedJson() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/news/search");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean();

        filter.doFilter(request, response, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("请先登录");
    }

    @Test
    void publicPathsAreAllowedWithoutLogin() throws Exception {
        List<String> paths = List.of(
                "/login.html",
                "/api/auth/login",
                "/api/auth/me",
                "/api/auth/logout",
                "/actuator/health",
                "/favicon.ico",
                "/error"
        );
        for (String path : paths) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean called = new AtomicBoolean();

            filter.doFilter(request, response, (req, res) -> called.set(true));

            assertThat(called).as("public path %s", path).isTrue();
        }
    }

    @Test
    void authenticatedSessionPassesThrough() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/dashboard.html");
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(AuthService.SESSION_USER, "admin");
        request.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean();

        filter.doFilter(request, response, (req, res) -> called.set(true));

        assertThat(called).isTrue();
    }
}
