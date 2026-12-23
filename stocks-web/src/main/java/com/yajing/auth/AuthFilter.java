package com.yajing.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * 全站登录过滤器。除登录页、认证接口和健康检查外，页面与 API 都需要已登录会话。
 */
@Component
public class AuthFilter extends OncePerRequestFilter {

    private static final Set<String> PUBLIC_PATHS = Set.of(
            "/login.html",
            "/api/auth/login",
            "/api/auth/me",
            "/api/auth/logout",
            "/favicon.ico",
            "/error"
    );

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (isPublicPath(path) || isAuthenticated(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (path.startsWith("/api/") || path.startsWith("/actuator/") || path.startsWith("/rgbj-server/")) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"msg\":\"请先登录\"}");
            return;
        }

        String next = path;
        if (request.getQueryString() != null) {
            next += "?" + request.getQueryString();
        }
        response.sendRedirect(request.getContextPath() + "/login.html?next="
                + URLEncoder.encode(next, StandardCharsets.UTF_8));
    }

    private boolean isPublicPath(String path) {
        return PUBLIC_PATHS.contains(path)
                || "/actuator/health".equals(path)
                || path.startsWith("/actuator/health/");
    }

    private boolean isAuthenticated(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(AuthService.SESSION_USER) instanceof String;
    }
}
