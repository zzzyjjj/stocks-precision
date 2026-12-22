package com.yajing.controller;


import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 *
 */
@RestController
@RequestMapping("/hello")
public class HelloController {

    /**
     * GET 查询
     * POST 保存、修改
     * PUT 更新
     * DELETE 删除
     * 访问：http://localhost:8080/hello/world
     */
    @GetMapping("/world")
    public String world(){
        return "朱雅静的测试";
    }
}
