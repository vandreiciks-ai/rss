package com.rss.dto;

import com.rss.entity.Article;

import java.time.Instant;

public record ArticleDto(
        Long id,
        Long feedId,
        String title,
        String link,
        String imageUrl,
        String summary,
        String sourceName,
        String sourceDomain,
        String topic,
        Instant publishedAt) {

    public static ArticleDto from(Article a) {
        return new ArticleDto(a.getId(), a.getFeedId(), a.getTitle(), a.getLink(), a.getImageUrl(), a.getSummary(),
                a.getSourceName(), a.getSourceDomain(), a.getTopic(), a.getPublishedAt());
    }

    /** Same article with a different title. */
    public ArticleDto withTitle(String newTitle) {
        return new ArticleDto(id, feedId, newTitle, link, imageUrl, summary, sourceName, sourceDomain, topic, publishedAt);
    }

    /** Same article with the visitor's own source name and topic. */
    public ArticleDto withSourceAndTopic(String source, String topicName) {
        return new ArticleDto(id, feedId, title, link, imageUrl, summary, source, sourceDomain, topicName, publishedAt);
    }
}
