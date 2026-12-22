package com.yajing.news.service;

import cn.hutool.json.JSONUtil;
import com.yajing.entity.BaiduTransEntity;
import com.yajing.news.config.NewsProperties;
import com.yajing.utils.TransApi;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 百度翻译增强步骤。失败不阻断主链路：记录日志后继续入库，
 * 质量规则会以 WARN 暴露“中文标题缺失”，便于后续补译/重放。
 */
@Service
@Slf4j
public class NewsTranslationService {

    @Resource
    private TransApi transApi;

    @Resource
    private NewsProperties newsProperties;

    @Value("${baidu.translate.host:}")
    private String host;

    public String translateOrNull(String title) {
        if (StringUtils.isBlank(title) || StringUtils.isBlank(host)
                || !newsProperties.getPipeline().getTranslation().isEnabled()) {
            return null;
        }
        int retries = Math.max(0, newsProperties.getPipeline().getTranslation().getRetries());
        for (int attempt = 0; attempt <= retries; attempt++) {
            try {
                String result = transApi.getTransResult(title, "en", "zh");
                if (StringUtils.isBlank(result)) {
                    throw new IllegalStateException("翻译结果为空");
                }
                BaiduTransEntity entity = JSONUtil.toBean(result, BaiduTransEntity.class);
                if (entity == null || entity.getTrans_result() == null || entity.getTrans_result().isEmpty()) {
                    throw new IllegalStateException("翻译结果缺少 trans_result");
                }
                List<BaiduTransEntity.TransResult> results = entity.getTrans_result();
                StringBuilder builder = new StringBuilder();
                for (BaiduTransEntity.TransResult item : results) {
                    if (item != null && StringUtils.isNotBlank(item.getDst())) {
                        if (builder.length() > 0) {
                            builder.append(' ');
                        }
                        builder.append(item.getDst().trim());
                    }
                }
                if (builder.length() > 0) {
                    return builder.toString();
                }
                throw new IllegalStateException("翻译结果 dst 为空");
            } catch (Exception e) {
                log.warn("标题翻译失败 attempt={}/{} title={}: {}", attempt + 1, retries + 1, title, e.getMessage());
                if (attempt < retries) {
                    sleep(newsProperties.getPipeline().getTranslation().getRetryBackoffMs());
                }
            }
        }
        return null;
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(Math.max(0, millis));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
