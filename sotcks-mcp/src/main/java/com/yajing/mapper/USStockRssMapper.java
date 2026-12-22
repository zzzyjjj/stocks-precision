package com.yajing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yajing.entity.StockCounts;
import com.yajing.entity.USStockRss;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/**
 * @description:
 * @author: 朱雅静
 * @date: 2026/3/24 14:07
 */
public interface USStockRssMapper extends BaseMapper<USStockRss> {
    public List<StockCounts> queryStockCountsBetweenDate(@Param("paramMap")Map<String,Object> map);

    public List<USStockRss> queryStockByTitleKeywords(@Param("keywords")List<String> titleKeywords);
}
