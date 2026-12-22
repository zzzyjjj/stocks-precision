package com.yajing.news.controller;

import com.yajing.dto.ApiResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 资讯平台接口错误映射：参数问题 400，检索/ES 不可用 503，其余 500。
 */
@Slf4j
@RestControllerAdvice(assignableTypes = {NewsSearchController.class, QualityController.class, AdminController.class})
public class NewsApiExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResult<Void>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(ApiResult.fail(400, e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResult<Void>> unavailable(Exception e) {
        log.error("资讯平台接口处理失败", e);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResult.fail(503, "依赖的检索或数据服务暂不可用"));
    }
}
