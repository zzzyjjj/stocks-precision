package com.yajing;

import com.yajing.interceptor.GtokenInterceptor;
import com.yajing.news.controller.AdminTokenInterceptor;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Resource
    private GtokenInterceptor gtokenInterceptor;

    @Resource
    private AdminTokenInterceptor adminTokenInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(gtokenInterceptor)
                .addPathPatterns("/rgbj-server/collect/sync/**");
        registry.addInterceptor(adminTokenInterceptor)
                .addPathPatterns("/api/admin/**");
    }
}
