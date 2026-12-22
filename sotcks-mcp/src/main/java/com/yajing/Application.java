package com.yajing;

import com.yajing.mcp.tool.DateTool;
import com.yajing.mcp.tool.EmailTool;
import com.yajing.mcp.tool.StockTool;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * @description:
 * @author: 朱雅静
 * @date: 2026/4/1 20:14
 */
@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class,args);
    }

    @Bean
    public ToolCallbackProvider registerMCPTools(DateTool dateTool,
                                                 EmailTool emailTool,
                                                 StockTool stockTool){
        return MethodToolCallbackProvider.builder()
                .toolObjects(dateTool,emailTool,stockTool)
                .build();
    }
}
