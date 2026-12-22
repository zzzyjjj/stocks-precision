package com.yajing.utils;

import com.microsoft.playwright.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class StockTitanPlaywrightCrawler {

    private static final String URL = "https://www.stocktitan.net/news/live.html";

    public static void main(String[] args) {

        String targetTitle =
                "Snipp Interactive Secures US$3 Million Contract, Largest in Company History";

        List<String> tags = getTags(targetTitle);

        System.out.println(tags);
    }

    public static List<String> getTags(String title) {

        List<String> result = new ArrayList<>();

        try (Playwright playwright = Playwright.create()) {

            Browser browser = playwright.chromium().launch(
                    new BrowserType.LaunchOptions()
                            .setHeadless(true) // 如果被检测可以改成 false，目前是无头模式。
            );

            BrowserContext context = browser.newContext(
                    new Browser.NewContextOptions()
                            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                                    "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            );

            Page page = context.newPage();

            // 打开页面
            page.navigate(URL);

            // 等待新闻加载出来（关键！）
            page.waitForSelector("div.news-row");

            // 获取完整 HTML（JS 渲染后的）
            String html = page.content();

            // 用 Jsoup 解析
            Document doc = Jsoup.parse(html);

            result = extractTagsByTitle(doc, title);

            browser.close();
        }

        return result;
    }

    /**
     * 根据标题提取 tags
     */
    private static List<String> extractTagsByTitle(Document doc, String title) {

        List<String> result = new ArrayList<>();

        Elements titleElements = doc.select("a.feed-link");

        for (Element titleEl : titleElements) {

            if (title.equals(titleEl.text().trim())) {

                Element newsRow = titleEl.closest("div.news-row");

                if (newsRow == null) continue;

                Elements tagElements = newsRow.select("div[name=tags] span.badge");

                for (Element tag : tagElements) {
                    result.add(tag.text().trim());
                }

                break;
            }
        }

        return result;
    }
}