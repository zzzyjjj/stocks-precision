package com.yajing.service;

import com.yajing.entity.USStockRss;

import java.time.LocalDateTime;

public interface StockService {

    public void saveStockNews(USStockRss stockRss);

    public Boolean isStockNewsExise(String stockRss,String link);

    public Long getStockUnusualCounts(USStockRss stockNews, LocalDateTime startDate, LocalDateTime endDate);

}
