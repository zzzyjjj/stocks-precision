package com.yajing.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 采集点位同步请求
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CollectSyncRequest {

    /** CREATE / UPDATE / DELETE / UPSERT */
    private String action;
    private String externalId;
    private String name;
    private String category;
    private String categoryName;
    private Double longitude;
    private Double latitude;
    /** yyyy-MM-dd HH:mm:ss */
    private String collectTime;
    /** yyyy-MM-dd HH:mm:ss */
    private String updateTime;
    /** 0 正常，1 已删除 */
    private Integer isDeleted;
}
