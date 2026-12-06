package com.rss.service;

import com.rss.entity.FeedRules;
import com.rss.repository.FeedRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Reads a feed's rules inside a transaction and returns a detached copy with plain collections,
 * so callers without a session (scheduler thread, controllers; open-in-view is off) can use them.
 */
@Service
public class FeedRulesLoader {

    private final FeedRepository feedRepository;

    public FeedRulesLoader(FeedRepository feedRepository) {
        this.feedRepository = feedRepository;
    }

    /** Snapshot of the feed's rules, or empty when the feed does not exist. */
    @Transactional(readOnly = true)
    public Optional<FeedRules> load(Long feedId) {
        if (feedId == null) return Optional.empty();
        return feedRepository.findById(feedId).map(f -> f.getRules().copy());
    }

    /** Snapshot of the feed's rules; default (unfiltered) rules when the feed is missing. */
    public FeedRules loadOrDefault(Long feedId) {
        return load(feedId).orElseGet(FeedRules::new);
    }
}
