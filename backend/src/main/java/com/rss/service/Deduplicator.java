package com.rss.service;

import com.rss.entity.Article;
import com.rss.feed.TitleSimilarity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Removes cross-source near-duplicate articles from a ranked list. */
public final class Deduplicator {

    private Deduplicator() {}

    /**
     * Single pass over a ranked list: keeps an article unless its title key is a near-duplicate
     * of an already kept article. Keeps the first occurrence and preserves input order.
     */
    public static List<Article> removeNearDuplicates(List<Article> rankedArticles, double threshold) {
        return removeNearDuplicates(rankedArticles, threshold, Article::getTitle);
    }

    /** Same single-pass algorithm over any item type, comparing the titles given by {@code titleFn}. */
    public static <T> List<T> removeNearDuplicates(List<T> items, double threshold, Function<T, String> titleFn) {
        List<T> kept = new ArrayList<>();
        if (items == null) return kept;
        List<String> keptKeys = new ArrayList<>();
        for (T item : items) {
            String key = TitleSimilarity.titleKey(titleFn.apply(item));
            boolean duplicate = false;
            for (String k : keptKeys) {
                if (TitleSimilarity.isNearDuplicate(k, key, threshold)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                kept.add(item);
                keptKeys.add(key);
            }
        }
        return kept;
    }
}
