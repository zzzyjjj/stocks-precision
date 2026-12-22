package com.yajing.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yajing.dto.ApiResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * 校验采集同步接口请求头 gtoken。
 */
@Component
public class GtokenInterceptor implements HandlerInterceptor {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${collect.sync.gtoken}")
    private String expectedToken;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String token = request.getHeader("gtoken");
        // 未配置 COLLECT_SYNC_GTOKEN 时关闭该接口，避免空 token 或默认 token 被误用。
        if (StringUtils.isBlank(expectedToken) || StringUtils.isBlank(token) || !expectedToken.equals(token)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(objectMapper.writeValueAsString(ApiResult.fail(401, "gtoken无效")));
            return false;
        }
        return true;
    }
}
