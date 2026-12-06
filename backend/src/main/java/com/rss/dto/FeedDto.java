package com.rss.dto;

import com.rss.entity.Feed;

import java.time.Instant;

/**
 * {@code rules} is read from the feed, so its rule collections must be initialised
 * (see FeedService.listFeeds and FeedService.feedDto).
 */
public record FeedDto(
        Long id,
        String url,
        String title,
        String topic,
        boolean enabled,
        Instant lastFetchedAt,
        String lastError,
        FeedRulesDto rules) {

    public static FeedDto from(Feed f) {
        return new FeedDto(f.getId(), f.getUrl(), f.getTitle(), f.getTopic(), f.isEnabled(),
                f.getLastFetchedAt(), f.getLastError(), FeedRulesDto.from(f.getRules()));
    }
}
