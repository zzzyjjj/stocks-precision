package com.yajing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.LocalDateTime;

/**
 * 采集点位同步数据
 */
@Data
@ToString
@NoArgsConstructor
@AllArgsConstructor
@TableName("collect_sync")
public class CollectSync {

    @TableId(type = IdType.AUTO)
    private Long id;
    @TableField("external_id")
    private String externalId;
    /** 对方传入的同步动作：CREATE / UPDATE / DELETE / UPSERT */
    @TableField("action")
    private String action;
    private String name;
    private String category;
    @TableField("category_name")
    private String categoryName;
    private Double longitude;
    private Double latitude;
    @TableField("collect_time")
    private LocalDateTime collectTime;
    @TableField("update_time")
    private LocalDateTime updateTime;
    @TableField("is_deleted")
    private Integer isDeleted;
}
