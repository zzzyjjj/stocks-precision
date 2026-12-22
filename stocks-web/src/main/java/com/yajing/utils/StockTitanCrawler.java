package com.yajing.utils;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class StockTitanCrawler {
    private static final String URL = "https://www.stocktitan.net/news/live.html";

    public List<String> getStockTags(String titleEn){

        // 1️⃣ 设置 chromedriver 路径（你的本地路径）
        System.setProperty("webdriver.chrome.driver", "E:\\developSoft\\chromedriver\\chromedriver.exe");

        // 2️⃣ 配置浏览器（防反爬）
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--disable-blink-features=AutomationControlled");
        options.addArguments("--start-maximized");
        options.addArguments("--headless=new"); // 新版无头模式（推荐）
        // ✅ 伪装浏览器
        options.addArguments("--user-agent=Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/146.0.0.0 Safari/537.36");
        // ✅ 必加（不然页面渲染不完整）
        options.addArguments("--window-size=1920,1080");
        // ✅ Linux/服务器防崩（本地可有可无）
        options.addArguments("--no-sandbox");
        options.addArguments("--disable-dev-shm-usage");


        WebDriver driver = new ChromeDriver(options);

        // ✅ 用来存标签
        List<String> tagList = new ArrayList<>();

        try {
            // 3️⃣ 打开网页
            driver.get(URL);

            // 4️⃣ 等待页面加载（简单处理）
            Thread.sleep(1000);

            // 5️⃣ 目标标题
//            String targetTitle = "AIxCrypto Acknowledges Conclusion of SEC Investigation with no Enforcement Action Involving majority controlling stockholder, Faraday Future and Reaffirms Strategic Focus";
            String targetTitle = titleEn;

            // 6️⃣ 获取所有新闻块
            List<WebElement> newsList = driver.findElements(By.cssSelector(".news-feed-content"));

            boolean found = false;

            for (WebElement news : newsList) {

                // 获取标题
                WebElement titleElement = news.findElement(By.cssSelector("[name=title] a"));
                String title = titleElement.getText().trim();

                // 判断是否匹配
                if (title.equals(targetTitle)) {

                    found = true;

                    // 获取标签
                    WebElement tagContainer = news.findElement(By.cssSelector("[name=tags]"));
                    List<WebElement> tagElements = tagContainer.findElements(By.tagName("span"));

                    System.out.println("✅ 找到目标新闻！");
                    System.out.println("标题：" + title);


                    for (WebElement tag : tagElements) {
                        tagList.add(tag.getText().trim());
                    }

                    //✅ 输出数组
                    System.out.println(tagList);

                    break;
                }
            }

            if (!found) {
                System.out.println("没找到目标标题（页面还没加载完 or 标题有变化）");
            }

        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            // 7️⃣ 关闭浏览器
            driver.quit();
        }
        return tagList;
    }

    public static void main(String[] args) {
//        getStockTags("Nebius Group Announces Closing of Private Offering of Convertible Senior Notes, With Aggregate Gross Proceeds of Approximately $4.3 Billion");
    }
}