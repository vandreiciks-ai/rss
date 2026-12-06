package com.rss.service;

import java.time.Instant;

/**
 * A feed entry's fields exactly as parsed, before any cleanup. Lets {@link FeedRuleEngine}
 * stay free of feed-parser and Spring types. {@code publishedAt} is the feed-supplied
 * date, or null when the entry has none.
 */
public record RawEntry(String title, String summary, String link, String imageUrl, Instant publishedAt) {
}
