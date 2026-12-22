package com.yajing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * MySQL（事实源）与 Elasticsearch（检索副本）一次对账的结果。
 */
@Data
@TableName("es_reconcile_record")
public class EsReconcileRecord {

    @TableId(type = IdType.AUTO)
    private Long id;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private Long durationMs;
    private LocalDateTime windowStart;
    private LocalDateTime windowEnd;
    private Long mysqlCount;
    private Long esCount;
    private Integer sampledMysql;
    private Integer sampledEs;
    private Integer missingInEs;
    private Integer extraInEs;
    private Boolean passed;
    private String detail;
}
