package com.yajing;

import io.github.cdimascio.dotenv.Dotenv;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

@SpringBootApplication
@ConfigurationPropertiesScan
public class StocksWebApplication {

    public static void main(String[] args) {
        loadDotenvFiles();
        SpringApplication.run(StocksWebApplication.class, args);
    }

    /**
     * IDE 工作目录可能是仓库根目录或 stocks-web，只读当前目录会漏掉
     * stocks-web/src/main/resources/.env 里的百度/钉钉配置，导致启动失败。
     */
    private static void loadDotenvFiles() {
        String userDir = System.getProperty("user.dir");
        Set<String> dirs = new LinkedHashSet<>();
        dirs.add(userDir);
        dirs.add(Path.of(userDir, "stocks-web").toString());
        dirs.add(Path.of(userDir, "src", "main", "resources").toString());
        dirs.add(Path.of(userDir, "stocks-web", "src", "main", "resources").toString());
        Path parent = Path.of(userDir).getParent();
        if (parent != null) {
            dirs.add(parent.toString());
            dirs.add(parent.resolve("src/main/resources").toString());
        }

        for (String dir : dirs) {
            Path envFile = Path.of(dir, ".env");
            if (!Files.isRegularFile(envFile)) {
                continue;
            }
            Dotenv dotenv = Dotenv.configure()
                    .directory(dir)
                    .filename(".env")
                    .ignoreIfMalformed()
                    .ignoreIfMissing()
                    .load();
            dotenv.entries().forEach(entry -> {
                if (System.getProperty(entry.getKey()) == null && System.getenv(entry.getKey()) == null) {
                    System.setProperty(entry.getKey(), entry.getValue());
                }
            });
        }
    }

    // 给外部 HTTP 调用设置超时，避免慢第三方拖死消费者线程。
    @Bean
    public RestTemplate restTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);
        return new RestTemplate(factory);
    }
}
