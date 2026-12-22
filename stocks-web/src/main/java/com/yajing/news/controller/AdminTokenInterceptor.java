package com.yajing.news.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yajing.dto.ApiResult;
import com.yajing.news.config.NewsProperties;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * 管理接口鉴权：仅在配置了 token 时强制校验，方便本地演示与部署环境切换。
 */
@Component
public class AdminTokenInterceptor implements HandlerInterceptor {

    @Resource
    private NewsProperties newsProperties;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String expected = newsProperties.getPipeline().getAdmin().getToken();
        if (StringUtils.isBlank(expected)) {
            return true;
        }
        String actual = request.getHeader("X-Admin-Token");
        if (expected.equals(actual)) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(ApiResult.fail(401, "管理接口鉴权失败")));
        return false;
    }
}
