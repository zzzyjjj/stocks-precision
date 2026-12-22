package com.yajing;

import com.yajing.news.config.NewsProperties;
import com.yajing.service.RssService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 定时采集调度器。采集发生异常时只记录日志，等待下一轮重试；
 * 下游通过 Kafka 偏移量和 news.dlq 观测失败，不在调度线程里吞掉单条数据。
 */
@Component
@EnableScheduling
@Slf4j
public class StockScheduler {

    @Resource
    private RssService rssService;

    @Resource
    private NewsProperties newsProperties;

    @Scheduled(cron = "${news.pipeline.collect-cron:*/59 * * * * ?}")
    public void getStockInfo() {
        if (!newsProperties.getPipeline().isCollectEnabled()) {
            return;
        }
        try {
            log.debug("开始采集股票资讯 {}", LocalDateTime.now());
            rssService.displayRss();
        } catch (Exception e) {
            log.error("股票资讯采集失败，等待下一轮重试", e);
        }
    }
}
