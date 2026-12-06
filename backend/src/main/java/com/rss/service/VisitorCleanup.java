package com.rss.service;

import com.rss.repository.FeedRepository;
import com.rss.repository.SubscriptionRepository;
import com.rss.repository.TopicLinkRepository;
import com.rss.repository.VisitorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Daily cleanup so abandoned data doesn't pile up:
 * 1. visitors not seen for rss.visitor.inactive-days are deleted with their subscriptions;
 * 2. visitor-added feeds that nobody follows any more are deleted with their articles.
 * Main feeds are never touched.
 */
@Component
public class VisitorCleanup {

    private static final Logger log = LoggerFactory.getLogger(VisitorCleanup.class);
    private static final int BATCH = 500;

    private final VisitorRepository visitorRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final TopicLinkRepository topicLinkRepository;
    private final FeedRepository feedRepository;
    private final FeedService feedService;
    private final int inactiveDays;

    public VisitorCleanup(VisitorRepository visitorRepository,
                          SubscriptionRepository subscriptionRepository,
                          TopicLinkRepository topicLinkRepository,
                          FeedRepository feedRepository,
                          FeedService feedService,
                          @Value("${rss.visitor.inactive-days:180}") int inactiveDays) {
        this.visitorRepository = visitorRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.topicLinkRepository = topicLinkRepository;
        this.feedRepository = feedRepository;
        this.feedService = feedService;
        this.inactiveDays = inactiveDays;
    }

    @Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT5M")
    public void run() {
        Instant cutoff = Instant.now().minus(inactiveDays, ChronoUnit.DAYS);
        List<Long> stale = visitorRepository.findIdsInactiveSince(cutoff);
        int topicLinksDeleted = 0;
        for (int i = 0; i < stale.size(); i += BATCH) {
            List<Long> batch = stale.subList(i, Math.min(i + BATCH, stale.size()));
            subscriptionRepository.deleteByVisitorIds(batch);
            topicLinksDeleted += topicLinkRepository.deleteByVisitorIds(batch);
            visitorRepository.deleteAllByIdInBatch(batch);
        }

        List<Long> orphans = feedRepository.findOrphanVisitorFeedIds();
        orphans.forEach(feedService::deleteFeedAndArticles);

        if (!stale.isEmpty() || !orphans.isEmpty()) {
            log.info("Cleanup: removed {} inactive visitors, {} topic links and {} unused visitor feeds",
                    stale.size(), topicLinksDeleted, orphans.size());
        }
    }
}
