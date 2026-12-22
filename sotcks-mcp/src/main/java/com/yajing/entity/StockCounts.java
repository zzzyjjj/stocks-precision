package com.yajing.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * @description:
 * @author: 朱雅静
 * @date: 2026/4/5 22:42
 */
@Data
@ToString
@NoArgsConstructor
@AllArgsConstructor
public class StockCounts {

    private String stockCode;//股票代码
    private String occurCounts;// 异动次数

}
