package com.yajing.mcp.tool;

import com.yajing.entity.StockCounts;
import com.yajing.entity.USStockRss;
import com.yajing.service.StockService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * @description:
 * @author: 朱雅静
 * @date: 2026/4/4 13:15
 */
@Component
@Slf4j
public class StockTool {

    @Resource
    private StockService stockService;

    @Tool(description = "根据股票代码查询股票信息数据")
    public List<USStockRss> queryStockInfoByCode(String stockCode){
        log.info("==========调用MCP工具：queryStockInfoByCode ==========");
        log.info(String.format("| stockCode:%s",stockCode));
        return stockService.queryStock(stockCode);
    }

    @Tool(description = "根据股票代码查询某段日期内的股票信息数据")
    public List<USStockRss> queryStockInfoByCodeBetweenDate(String stockCode,String startDate ,String endDate){
        log.info("======== 调用MCP工具：queryStockInfoByCodeBetweenDate() ========");
        log.info(String.format("| stockCode:%s",stockCode));
        log.info(String.format("| startDate:%s", startDate));
        log.info(String.format("| endDate:%s", endDate));

        return stockService.betweenDate(stockCode,startDate,endDate);
    }

    @Tool(description = "查询某日期段内的哪些股票出现的次数超过指定的目标次数")
    public List<StockCounts> queryStockCountsBetweenDate(Integer targetCounts, String startDate , String endDate){
        log.info("======== 调用MCP工具：queryStockCountsBetweenDate() ========");
        log.info(String.format("| targetCounts:%s",targetCounts));
        log.info(String.format("| startDate:%s", startDate));
        log.info(String.format("| endDate:%s", endDate));

        return stockService.queryStockCountsBetweenDate(targetCounts,startDate,endDate);
    }

    @Tool(description = "根据标题关键字来查询股票信息数据")
    public List<USStockRss> queryStockByTitleKeywords(List<String> titleKeywords){
        log.info("======== 调用MCP工具：queryStockByTitleKeywords() ========");
        log.info(String.format("| targetCounts:%s",titleKeywords));

        return stockService.queryStockByTitleKeywords(titleKeywords);
    }
}
