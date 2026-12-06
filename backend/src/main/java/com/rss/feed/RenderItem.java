package com.rss.feed;

import java.time.Instant;

/** Public-safe projection of an article for rendering; carries no visitor, feed or rule data. */
public record RenderItem(
        String uid,
        String title,
        String link,
        String summary,
        String imageUrl,
        String sourceName,
        String sourceDomain,
        Instant publishedAt) {
}
