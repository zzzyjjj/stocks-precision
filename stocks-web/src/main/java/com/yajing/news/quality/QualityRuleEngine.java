package com.yajing.news.quality;

import com.yajing.entity.USStockRss;
import com.yajing.news.util.SimHash;
import com.yajing.news.util.UrlNormalizer;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 配置驱动的规则执行器。每篇文章执行全部启用的规则，返回逐条结果。
 * 不引入规则引擎中间件：规则种类有限、可解释性要求高，代码路径越短越容易排查。
 */
@Component
public class QualityRuleEngine {

    private final List<QualityRuleConfig> rules;
    private final QualityDataProvider dataProvider;
    private final Map<String, Pattern> patterns = new HashMap<>();

    public QualityRuleEngine(QualityRuleRegistry registry, QualityDataProvider dataProvider) {
        this.rules = registry.getRules();
        this.dataProvider = dataProvider;
        for (QualityRuleConfig rule : rules) {
            if ("REGEX".equals(rule.getType())) {
                patterns.put(rule.getCode(), Pattern.compile(rule.getPattern()));
            }
        }
    }

    public List<QualityRuleResult> evaluate(USStockRss article) {
        List<QualityRuleResult> results = new ArrayList<>(rules.size());
        for (QualityRuleConfig rule : rules) {
            if (!rule.isEnabled()) {
                continue;
            }
            try {
                results.add(evaluateRule(rule, article));
            } catch (Exception e) {
                results.add(failed(rule, "规则执行异常: " + e.getMessage()));
            }
        }
        return results;
    }

    private QualityRuleResult evaluateRule(QualityRuleConfig rule, USStockRss article) {
        Object value = fieldValue(article, rule.getField());
        String type = rule.getType();
        switch (type) {
            case "REQUIRED" -> {
                if (isMissing(value)) {
                    return failed(rule, rule.getField() + " 为空");
                }
            }
            case "MAX_LENGTH" -> {
                String text = asString(value);
                if (text != null && text.length() > rule.getMaxLength()) {
                    return failed(rule, rule.getField() + " 长度超过 " + rule.getMaxLength());
                }
            }
            case "REGEX" -> {
                if (isMissing(value)) {
                    return failed(rule, rule.getField() + " 为空，无法进行格式校验");
                }
                Pattern pattern = patterns.get(rule.getCode());
                if (!pattern.matcher(asString(value)).matches()) {
                    return failed(rule, rule.getField() + " 格式不合法");
                }
            }
            case "URL" -> {
                if (isMissing(value)) {
                    return failed(rule, rule.getField() + " 为空");
                }
                try {
                    UrlNormalizer.normalize(asString(value));
                } catch (IllegalArgumentException e) {
                    return failed(rule, rule.getField() + " 不是合法 URL: " + e.getMessage());
                }
            }
            case "ENUM" -> {
                if (isMissing(value)) {
                    return failed(rule, rule.getField() + " 为空");
                }
                String text = asString(value);
                boolean matched = rule.getValues().stream().anyMatch(v -> v.equalsIgnoreCase(text));
                if (!matched) {
                    return failed(rule, rule.getField() + " 不在枚举范围内: " + text);
                }
            }
            case "NOT_FUTURE" -> {
                if (!(value instanceof LocalDateTime time)) {
                    return failed(rule, rule.getField() + " 不是有效时间");
                }
                LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
                int tolerance = rule.getToleranceMinutes() == null ? 15 : rule.getToleranceMinutes();
                if (time.isAfter(now.plusMinutes(tolerance))) {
                    return failed(rule, rule.getField() + " 晚于当前 UTC 时间");
                }
            }
            case "TIME_OFFSET" -> {
                Object other = fieldValue(article, rule.getOtherField());
                if (!(value instanceof LocalDateTime first) || !(other instanceof LocalDateTime second)) {
                    return failed(rule, "时间字段缺失，无法校验偏移");
                }
                int offsetMinutes = (rule.getOffsetHours() == null ? 8 : rule.getOffsetHours()) * 60;
                long actualMinutes = Duration.between(first, second).toMinutes();
                if (Math.abs(actualMinutes - offsetMinutes) > 1) {
                    return failed(rule, rule.getField() + " 与 " + rule.getOtherField()
                            + " 偏移应为 " + offsetMinutes + " 分钟，实际 " + actualMinutes);
                }
            }
            case "DEDUP_URL" -> {
                String urlHash = article.getUrlHash();
                if (StringUtils.isBlank(urlHash)) {
                    try {
                        urlHash = UrlNormalizer.hash(asString(value));
                    } catch (IllegalArgumentException e) {
                        return failed(rule, "URL 无法归一化，不能去重");
                    }
                }
                if (dataProvider.existsByUrlHash(urlHash, article.getId())) {
                    return failed(rule, "URL 已存在，精确去重命中");
                }
            }
            case "DEDUP_SIMHASH" -> {
                String simhash = article.getSimhash();
                if (StringUtils.isBlank(simhash)) {
                    return failed(rule, "simhash 缺失，无法做近似重复检测");
                }
                long current;
                try {
                    current = SimHash.fromHex(simhash);
                } catch (IllegalArgumentException e) {
                    return failed(rule, "simhash 格式非法");
                }
                int threshold = rule.getMaxHammingDistance() == null ? 3 : rule.getMaxHammingDistance();
                int days = rule.getCandidateDays() == null ? 7 : rule.getCandidateDays();
                LocalDateTime from = LocalDateTime.now(ZoneOffset.UTC).minusDays(days);
                List<USStockRss> candidates = dataProvider.findRecentSimhashCandidates(
                        article.getStockCode(), from, article.getId());
                for (USStockRss candidate : candidates) {
                    if (StringUtils.isBlank(candidate.getSimhash())) {
                        continue;
                    }
                    try {
                        int distance = SimHash.hamming(current, SimHash.fromHex(candidate.getSimhash()));
                        if (distance <= threshold) {
                            return failed(rule, "近似重复命中记录 " + candidate.getId()
                                    + "，汉明距离=" + distance + "，阈值=" + threshold);
                        }
                    } catch (IllegalArgumentException ignored) {
                        // 单条历史脏数据不阻断新数据检测
                    }
                }
            }
            case "MAX_LATENCY" -> {
                Object other = fieldValue(article, rule.getOtherField());
                if (!(value instanceof LocalDateTime published) || !(other instanceof LocalDateTime fetched)) {
                    return failed(rule, "采集/发布时间缺失，无法计算时效性");
                }
                long minutes = Duration.between(published, fetched).toMinutes();
                int maxHours = rule.getMaxHours() == null ? 24 : rule.getMaxHours();
                if (minutes > maxHours * 60L) {
                    return failed(rule, "采集延迟 " + minutes + " 分钟，超过 " + maxHours + " 小时");
                }
            }
            default -> throw new IllegalStateException("不支持的规则类型: " + type);
        }
        return new QualityRuleResult(rule.getCode(), rule.getDimension(), RuleSeverity.valueOf(rule.getSeverity()),
                true, rule.getField(), null);
    }

    private QualityRuleResult failed(QualityRuleConfig rule, String detail) {
        String message = StringUtils.isBlank(rule.getMessage()) ? detail : rule.getMessage();
        if (StringUtils.isNotBlank(detail) && !message.contains(detail)) {
            message = message + " (" + detail + ")";
        }
        return new QualityRuleResult(rule.getCode(), rule.getDimension(), RuleSeverity.valueOf(rule.getSeverity()),
                false, rule.getField(), message);
    }

    private boolean isMissing(Object value) {
        if (value == null) {
            return true;
        }
        return value instanceof String text && text.isBlank();
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Object fieldValue(USStockRss article, String field) {
        if (StringUtils.isBlank(field)) {
            return null;
        }
        return switch (field) {
            case "id" -> article.getId();
            case "stockCode" -> article.getStockCode();
            case "title" -> article.getTitle();
            case "titleZh" -> article.getTitleZh();
            case "link" -> article.getLink();
            case "source" -> article.getSource();
            case "urlHash" -> article.getUrlHash();
            case "simhash" -> article.getSimhash();
            case "contentHash" -> article.getContentHash();
            case "content" -> article.getContent();
            case "sentiment" -> article.getSentiment();
            case "topics" -> article.getTopics();
            case "entities" -> article.getEntities();
            case "summary" -> article.getSummary();
            case "llmModel" -> article.getLlmModel();
            case "status" -> article.getStatus();
            case "tags" -> article.getTags();
            case "pubDateGmt" -> article.getPubDateGmt();
            case "pubDateBj" -> article.getPubDateBj();
            case "fetchedAt" -> article.getFetchedAt();
            case "taggedAt" -> article.getTaggedAt();
            case "indexedAt" -> article.getIndexedAt();
            case "cleanPublishedAt" -> article.getCleanPublishedAt();
            case "notifiedAt" -> article.getNotifiedAt();
            default -> throw new IllegalArgumentException("不支持的规则字段: " + field);
        };
    }
}
