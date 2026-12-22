package com.yajing.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.yajing.dto.ApiResult;
import com.yajing.dto.CollectSyncData;
import com.yajing.dto.CollectSyncRequest;
import com.yajing.entity.CollectSync;
import com.yajing.mapper.CollectSyncMapper;
import com.yajing.service.CollectSyncService;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Set;

/**
 * 按 externalId 幂等保存采集点位：CREATE/UPDATE/UPSERT 写入或覆盖，DELETE 逻辑删除。
 */
@Service
public class CollectSyncServiceImpl implements CollectSyncService {

    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Set<String> ACTIONS = Set.of("CREATE", "UPDATE", "DELETE", "UPSERT");

    @Resource
    private CollectSyncMapper collectSyncMapper;

    @Override
    public ApiResult<CollectSyncData> addSync(CollectSyncRequest request) {
        if (request == null) {
            return ApiResult.fail(400, "请求体不能为空");
        }

        String action = StringUtils.trimToEmpty(request.getAction()).toUpperCase(Locale.ROOT);
        if (!ACTIONS.contains(action)) {
            return ApiResult.fail(400, "action 必须是 CREATE、UPDATE、DELETE 或 UPSERT");
        }
        if (StringUtils.isBlank(request.getExternalId())) {
            return ApiResult.fail(400, "externalId 不能为空");
        }

        String externalId = request.getExternalId().trim();
        CollectSync existing = collectSyncMapper.selectOne(
                new QueryWrapper<CollectSync>().eq("external_id", externalId).last("LIMIT 1"));

        try {
            if ("DELETE".equals(action)) {
                return handleDelete(request, existing, externalId);
            }
            return handleSave(request, existing, externalId, action);
        } catch (IllegalArgumentException e) {
            return ApiResult.fail(400, e.getMessage());
        }
    }

    private ApiResult<CollectSyncData> handleDelete(CollectSyncRequest request, CollectSync existing, String externalId) {
        if (request.getIsDeleted() != null && request.getIsDeleted() != 1) {
            return ApiResult.fail(400, "DELETE 时 isDeleted 必须为 1");
        }
        LocalDateTime updateTime = parseDateTime(request.getUpdateTime(), false);
        if (existing == null) {
            CollectSync record = new CollectSync();
            record.setExternalId(externalId);
            record.setIsDeleted(1);
            record.setAction("DELETE");
            record.setUpdateTime(updateTime != null ? updateTime : LocalDateTime.now());
            collectSyncMapper.insert(record);
        } else {
            existing.setIsDeleted(1);
            existing.setAction("DELETE");
            if (updateTime != null) {
                existing.setUpdateTime(updateTime);
            } else {
                existing.setUpdateTime(LocalDateTime.now());
            }
            collectSyncMapper.updateById(existing);
        }
        return ApiResult.success(new CollectSyncData(externalId));
    }

    private ApiResult<CollectSyncData> handleSave(CollectSyncRequest request, CollectSync existing,
                                                 String externalId, String action) {
        if ("CREATE".equals(action) && existing == null) {
            validateRequiredFields(request);
        } else if ("UPDATE".equals(action) && existing == null) {
            return ApiResult.fail(400, "记录不存在，无法 UPDATE，请使用 CREATE 或 UPSERT");
        } else if (existing == null) {
            validateRequiredFields(request);
        }

        CollectSync record = existing != null ? existing : new CollectSync();
        record.setExternalId(externalId);
        record.setAction(action);
        mergeFields(request, record, existing == null);

        if (existing == null) {
            if (record.getIsDeleted() == null) {
                record.setIsDeleted(0);
            }
            collectSyncMapper.insert(record);
        } else {
            collectSyncMapper.updateById(record);
        }
        return ApiResult.success(new CollectSyncData(externalId));
    }

    private void validateRequiredFields(CollectSyncRequest request) {
        if (StringUtils.isBlank(request.getName())) {
            throw new IllegalArgumentException("name 不能为空");
        }
        if (StringUtils.isBlank(request.getCategory())) {
            throw new IllegalArgumentException("category 不能为空");
        }
        if (request.getLongitude() == null) {
            throw new IllegalArgumentException("longitude 不能为空");
        }
        if (request.getLatitude() == null) {
            throw new IllegalArgumentException("latitude 不能为空");
        }
        if (StringUtils.isBlank(request.getUpdateTime())) {
            throw new IllegalArgumentException("updateTime 不能为空");
        }
    }

    private void mergeFields(CollectSyncRequest request, CollectSync record, boolean creating) {
        if (request.getName() != null) {
            record.setName(request.getName());
        }
        if (request.getCategory() != null) {
            record.setCategory(request.getCategory());
        }
        if (request.getCategoryName() != null) {
            record.setCategoryName(request.getCategoryName());
        }
        if (request.getLongitude() != null) {
            record.setLongitude(request.getLongitude());
        }
        if (request.getLatitude() != null) {
            record.setLatitude(request.getLatitude());
        }
        if (request.getIsDeleted() != null) {
            record.setIsDeleted(request.getIsDeleted());
        } else if (creating) {
            record.setIsDeleted(0);
        }

        LocalDateTime collectTime = parseDateTime(request.getCollectTime(), false);
        if (collectTime != null) {
            record.setCollectTime(collectTime);
        } else if (creating) {
            record.setCollectTime(LocalDateTime.now());
        }

        LocalDateTime updateTime = parseDateTime(request.getUpdateTime(), creating);
        if (updateTime != null) {
            record.setUpdateTime(updateTime);
        } else if (creating) {
            record.setUpdateTime(LocalDateTime.now());
        }
    }

    private LocalDateTime parseDateTime(String value, boolean required) {
        if (StringUtils.isBlank(value)) {
            if (required) {
                throw new IllegalArgumentException("时间格式必须为 yyyy-MM-dd HH:mm:ss");
            }
            return null;
        }
        try {
            return LocalDateTime.parse(value.trim(), DATE_TIME_FORMATTER);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("时间格式必须为 yyyy-MM-dd HH:mm:ss");
        }
    }
}
