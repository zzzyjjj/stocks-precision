package com.yajing.service;

import com.yajing.entity.StockCounts;
import com.yajing.entity.USStockRss;

import java.util.List;

/**
 * @description:
 * @author: 朱雅静
 * @date: 2026/4/4 13:40
 */
public interface StockService {

    /**
     * 根据股票代码查询股票数据
     */
    public List<USStockRss> queryStock(String stockCode);

    /**
     * 查询时间段内的股票数据
     * @param stockCode
     * @param startDate
     * @param endDate
     * @return
     */
    public List<USStockRss> betweenDate(String stockCode,String startDate ,String endDate);

    /**
     * 查询指定日期段内异动次数超过指定次数
     * @param targetCounts
     * @param startDate
     * @param endDate
     * @return
     */
    public List<StockCounts> queryStockCountsBetweenDate(Integer targetCounts,String startDate,String endDate);

    /**
     * 根据标题关键字查询股票数据
     * @param titleKeywords
     * @return
     */
    public List<USStockRss> queryStockByTitleKeywords(List<String> titleKeywords);
}
