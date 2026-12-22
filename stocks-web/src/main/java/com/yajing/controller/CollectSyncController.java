package com.yajing.controller;

import com.yajing.dto.ApiResult;
import com.yajing.dto.CollectSyncData;
import com.yajing.dto.CollectSyncRequest;
import com.yajing.service.CollectSyncService;
import jakarta.annotation.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 采集点位同步接口，供外部系统推送 CREATE / UPDATE / DELETE / UPSERT。
 * 文档约定 JSON；同时兼容 ApiPost 默认的 form-data，避免 Content type not supported。
 */
@RestController
@RequestMapping("/rgbj-server/collect/sync")
public class CollectSyncController {

    @Resource
    private CollectSyncService collectSyncService;

    @PostMapping(value = "/addSync", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiResult<CollectSyncData>> addSyncJson(@RequestBody CollectSyncRequest request) {
        return toResponse(collectSyncService.addSync(request));
    }

    @PostMapping(value = "/addSync", consumes = {
            MediaType.MULTIPART_FORM_DATA_VALUE,
            MediaType.APPLICATION_FORM_URLENCODED_VALUE
    })
    public ResponseEntity<ApiResult<CollectSyncData>> addSyncForm(@ModelAttribute CollectSyncRequest request) {
        return toResponse(collectSyncService.addSync(request));
    }

    private ResponseEntity<ApiResult<CollectSyncData>> toResponse(ApiResult<CollectSyncData> result) {
        if (result.getCode() != null && result.getCode() == 200) {
            return ResponseEntity.ok(result);
        }
        HttpStatus status = result.getCode() != null && result.getCode() >= 400 && result.getCode() < 600
                ? HttpStatus.valueOf(result.getCode())
                : HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status).body(result);
    }
}
