package com.yajing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yajing.dto.QualityDimensionAggregate;
import com.yajing.entity.DataQualityResult;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

public interface DataQualityResultMapper extends BaseMapper<DataQualityResult> {

    @Select("""
            SELECT r.dimension AS dimension,
                   COUNT(*) AS evaluated,
                   COALESCE(SUM(r.passed), 0) AS passed
            FROM data_quality_result r
            JOIN us_stock_rss n ON n.id = r.article_id
            WHERE n.pub_date_gmt >= #{from} AND n.pub_date_gmt < #{to}
              AND n.status <> 'DUPLICATE'
            GROUP BY r.dimension
            """)
    List<QualityDimensionAggregate> aggregateByDimension(@Param("from") LocalDateTime from,
                                                        @Param("to") LocalDateTime to);

    @Select("""
            SELECT COUNT(DISTINCT r.article_id)
            FROM data_quality_result r
            JOIN us_stock_rss n ON n.id = r.article_id
            WHERE n.pub_date_gmt >= #{from} AND n.pub_date_gmt < #{to}
              AND n.status <> 'DUPLICATE'
            """)
    long countEvaluatedArticles(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("""
            SELECT r.*
            FROM data_quality_result r
            JOIN us_stock_rss n ON n.id = r.article_id
            WHERE r.passed = 0
              AND n.pub_date_gmt >= #{from} AND n.pub_date_gmt < #{to}
              AND n.status <> 'DUPLICATE'
            ORDER BY r.evaluated_at DESC, r.id DESC
            LIMIT #{limit}
            """)
    List<DataQualityResult> recentViolations(@Param("from") LocalDateTime from,
                                            @Param("to") LocalDateTime to,
                                            @Param("limit") int limit);
}
