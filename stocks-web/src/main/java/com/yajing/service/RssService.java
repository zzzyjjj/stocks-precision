package com.yajing.service;

import com.rometools.rome.feed.synd.SyndEntry;

import java.util.List;

/**
 * @description:
 * @author: 朱雅静
 * @date: 2026/3/22 21:35
 */
public interface RssService {

    public void displayRss() throws Exception;
    public List<SyndEntry> fetchRssReed(String rssUrl) throws Exception;
}
