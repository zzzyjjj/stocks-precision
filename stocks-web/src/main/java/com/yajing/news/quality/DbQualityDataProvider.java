package com.yajing.news.quality;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.yajing.entity.USStockRss;
import com.yajing.mapper.USStockRssMapper;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
public class DbQualityDataProvider implements QualityDataProvider {

    @Resource
    private USStockRssMapper usStockRssMapper;

    @Override
    public boolean existsByUrlHash(String urlHash, String excludeId) {
        if (StringUtils.isBlank(urlHash)) {
            return false;
        }
        QueryWrapper<USStockRss> wrapper = new QueryWrapper<USStockRss>()
                .eq("url_hash", urlHash);
        if (StringUtils.isNotBlank(excludeId)) {
            wrapper.ne("id", excludeId);
        }
        return usStockRssMapper.selectCount(wrapper) > 0;
    }

    @Override
    public List<USStockRss> findRecentSimhashCandidates(String stockCode, LocalDateTime from, String excludeId) {
        if (StringUtils.isBlank(stockCode)) {
            return List.of();
        }
        QueryWrapper<USStockRss> wrapper = new QueryWrapper<USStockRss>()
                .eq("stock_code", stockCode)
                .ge("pub_date_gmt", from)
                .isNotNull("simhash")
                .orderByDesc("pub_date_gmt")
                .last("LIMIT 1000");
        if (StringUtils.isNotBlank(excludeId)) {
            wrapper.ne("id", excludeId);
        }
        return usStockRssMapper.selectList(wrapper);
    }
}
