package com.yajing.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 站点登录、退出和登录状态接口。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody(required = false) LoginRequest request,
                                                     HttpServletRequest httpRequest) {
        if (!authService.isConfigured()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("msg", "登录尚未配置"));
        }
        String username = request == null || request.username() == null ? "" : request.username().trim();
        String password = request == null || request.password() == null ? "" : request.password();
        if (!authService.authenticate(username, password)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("msg", "用户名或密码错误"));
        }

        HttpSession session = httpRequest.getSession(true);
        if (httpRequest.getRequestedSessionId() != null && httpRequest.isRequestedSessionIdValid()) {
            httpRequest.changeSessionId();
        }
        session.setAttribute(AuthService.SESSION_USER, username);
        return ResponseEntity.ok(Map.of("authenticated", true, "username", username));
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return Map.of("authenticated", false);
    }

    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        Object user = session == null ? null : session.getAttribute(AuthService.SESSION_USER);
        if (user instanceof String username) {
            return Map.of("authenticated", true, "username", username);
        }
        return Map.of("authenticated", false);
    }

    public record LoginRequest(String username, String password) {
    }
}
