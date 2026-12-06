package com.rss.service;

import com.rss.entity.Article;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Limits how many articles from one source appear in a ranked list.
 * Pure and stateless.
 */
final class SourceCapSelector {

    private SourceCapSelector() {}

    /**
     * Scans {@code rankedArticles} in order and keeps an article only while its
     * source (by {@code sourceName}) has fewer than {@code maxPerSource} kept articles.
     * The result is a subsequence of the input in the same order.
     */
    static List<Article> capPerSource(List<Article> rankedArticles, int maxPerSource) {
        List<Article> kept = new ArrayList<>();
        if (rankedArticles == null) return kept;
        Map<String, Integer> counts = new HashMap<>();
        for (Article a : rankedArticles) {
            String source = a.getSourceName();
            int n = counts.getOrDefault(source, 0);
            if (n < maxPerSource) {
                counts.put(source, n + 1);
                kept.add(a);
            }
        }
        return kept;
    }
}
