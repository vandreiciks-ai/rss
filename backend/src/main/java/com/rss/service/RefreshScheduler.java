package com.rss.service;

import com.rss.entity.Feed;
import com.rss.repository.ArticleRepository;
import com.rss.repository.FeedRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Optionally seeds default feeds on startup and refreshes followed feeds on a schedule. */
@Component
public class RefreshScheduler {

    private static final Logger log = LoggerFactory.getLogger(RefreshScheduler.class);

    private final FeedRepository feedRepository;
    private final ArticleRepository articleRepository;
    private final FeedService feedService;
    private final boolean seedDefaults;
    private final List<KeywordTopics.Definition> keywordTopics;

    public RefreshScheduler(FeedRepository feedRepository,
                            ArticleRepository articleRepository,
                            FeedService feedService,
                            @Value("${rss.seed-default-feeds:false}") boolean seedDefaults) {
        this.feedRepository = feedRepository;
        this.articleRepository = articleRepository;
        this.feedService = feedService;
        this.seedDefaults = seedDefaults;
        // Fails startup if a keyword topic collides with a feed topic.
        this.keywordTopics = KeywordTopics.validate(KeywordTopics.ALL, DefaultFeeds.TOPIC_ORDER);
    }

    /** Keyword topics with missing source topics dropped. */
    public List<KeywordTopics.Definition> keywordTopics() {
        return keywordTopics;
    }

    /**
     * Off by default (rss.seed-default-feeds=false): the site is user-driven and only feeds that
     * visitors follow are fetched. Set rss.seed-default-feeds=true to switch it back on.
     * When on, keeps the database in line with {@link DefaultFeeds}:
     * - inserts default feeds whose URL is not in the database yet;
     * - updates the topic and name of existing default feeds when they change in the code
     *   (e.g. "Latvia (RU)" -> "Латвия: Новости"), and moves their stored articles along;
     * - removes retired default feeds (kept as private feeds if visitors follow them).
     * A default feed you remove comes back on the next start; pause it instead, or set
     * rss.seed-default-feeds=false.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        if (!seedDefaults) {
            return;
        }
        int added = 0;
        int updated = 0;
        for (DefaultFeeds.Seed s : DefaultFeeds.FEEDS) {
            Feed existing = feedRepository.findByUrl(s.url()).orElse(null);
            if (existing == null) {
                Feed feed = new Feed();
                feed.setUrl(s.url());
                feed.setTitle(s.title());
                feed.setTopic(s.topic());
                if (s.initialRules() != null) {
                    feed.setRules(s.initialRules()); // only newly created feeds get seed rules
                }
                feedRepository.save(feed);
                added++;
                continue;
            }
            // Existing feeds keep their Admin-set rules: the update runs on a managed entity in a
            // transaction, so only the changed columns are written and rule collections are untouched.
            if (feedService.syncDefaultFeed(existing.getId(), s.title(), s.topic())) {
                articleRepository.retag(existing.getId(), s.topic(), s.title());
                updated++;
            }
        }
        int retired = 0;
        for (String url : DefaultFeeds.RETIRED_URLS) {
            Feed old = feedRepository.findByUrl(url).orElse(null);
            if (old != null && old.isDefaultFeed()) {
                feedService.deleteFeed(old.getId()); // demotes to private instead if visitors follow it
                retired++;
            }
        }
        if (added + updated + retired > 0) {
            log.info("Default feeds: {} added, {} updated, {} retired", added, updated, retired);
        }
    }

    @Scheduled(fixedDelayString = "${rss.refresh.interval-ms:900000}",
            initialDelayString = "${rss.refresh.initial-delay-ms:10000}")
    public void refresh() {
        feedService.refreshAll();
    }
}
