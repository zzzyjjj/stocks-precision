package com.yajing.news.service;

import com.yajing.entity.USStockMsg;
import com.yajing.entity.USStockRss;
import com.yajing.mapper.USStockRssMapper;
import com.yajing.news.config.NewsProperties;
import com.yajing.service.StockService;
import com.yajing.utils.DingTalkApi;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * 保留原有钉钉通知，但从采集线程搬到“ES 已索引”之后，
 * 并用 notified_at 防止 Kafka 重复投递造成重复推送。
 */
@Service
@Slf4j
public class NewsNotificationService {

    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @Resource
    private DingTalkApi dingTalkApi;

    @Resource
    private StockService stockService;

    @Resource
    private USStockRssMapper usStockRssMapper;

    @Resource
    private NewsProperties newsProperties;

    @Value("${dingding.token:}")
    private String token;

    @Value("${dingding.secret:}")
    private String secret;

    public void notifyIfNeeded(USStockRss article) {
        if (!newsProperties.getPipeline().getNotify().isEnabled() || article.getNotifiedAt() != null
                || StringUtils.isBlank(token) || StringUtils.isBlank(secret)) {
            return;
        }
        try {
            USStockMsg message = new USStockMsg();
            message.setStockCode(article.getStockCode());
            message.setTitle(article.getTitle());
            message.setTitleZh(article.getTitleZh());
            message.setPubDateBj(article.getPubDateBj() == null ? null
                    : article.getPubDateBj().format(DATE_TIME_FORMATTER));
            message.setTags(article.getTags());
            message.setCounts24Hour(count(article, article.getPubDateGmt().minusHours(24)));
            message.setCounts3Day(count(article, article.getPubDateGmt().minusDays(3)));
            message.setCounts1Week(count(article, article.getPubDateGmt().minusWeeks(1)));
            dingTalkApi.sendMessage(dingTalkApi.formatStockInfo(message));
            article.setNotifiedAt(LocalDateTime.now(ZoneOffset.UTC));
            usStockRssMapper.updateById(article);
        } catch (Exception e) {
            // 通知是旁路能力，失败不影响检索主链路。
            log.warn("钉钉通知发送失败 articleId={}: {}", article.getId(), e.getMessage());
        }
    }

    private Integer count(USStockRss article, LocalDateTime start) {
        LocalDateTime end = article.getPubDateGmt().plusMinutes(1);
        return stockService.getStockUnusualCounts(article, start, end).intValue();
    }
}
