package com.yajing.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.List;

/**
 * @description:
 * @author: 朱雅静
 * @date: 2026/3/30 12:21
 */
@Data
@ToString
@NoArgsConstructor
@AllArgsConstructor
public class BaiduTransEntity {
    private String from;

    private String to;

    private List<TransResult> trans_result;

    @Data
    @ToString
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TransResult {//嵌套内部类
        private String src;
        private String dst;
    }

        /*{
        "from":"en",
        "to":"zh",
        "trans_result":[
                {
                    "src":"title en",
                    "dst":"title zh"
                }
        ]
        }*/
}
