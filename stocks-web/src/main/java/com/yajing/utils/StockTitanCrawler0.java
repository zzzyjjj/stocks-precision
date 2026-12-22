package com.yajing.utils;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

public class StockTitanCrawler0 {

    public static void main(String[] args) throws Exception {
        String url = "https://www.stocktitan.net/news/live.html";

        Document doc = Jsoup.connect(url)
                .userAgent("Mozilla/5.0")
                .timeout(10000)
                .get();

        // 目标标题
        String targetTitle = "Willis partners with Circle Asia to launch Asia’s first insurance facility for collectors and galleries";

        // 所有新闻块
        Elements newsList = doc.select(".news-feed-content");

        for (Element news : newsList) {

            // 标题
            Element titleElement = news.selectFirst("[name=title] a");

            if (titleElement == null) continue;

            String title = titleElement.text().trim();

            if (targetTitle.equals(title)) {

                // 标签
                Elements tags = news.select("[name=tags] .tag");

                System.out.println("匹配标题: " + title);
                System.out.println("标签:");

                for (Element tag : tags) {
                    System.out.println("- " + tag.text());
                }

                break;
            }
        }
    }
}