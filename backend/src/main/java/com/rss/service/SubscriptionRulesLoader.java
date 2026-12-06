package com.rss.service;

import com.rss.entity.FeedRules;
import com.rss.entity.Subscription;
import com.rss.repository.SubscriptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

/** Loads all of a visitor's per-subscription rules with a single query. */
@Service
public class SubscriptionRulesLoader {

    private final SubscriptionRepository subscriptionRepository;

    public SubscriptionRulesLoader(SubscriptionRepository subscriptionRepository) {
        this.subscriptionRepository = subscriptionRepository;
    }

    /** Rules keyed by feed id. Rules are a converted column, so the values are plain detached objects. */
    @Transactional(readOnly = true)
    public Map<Long, FeedRules> loadByVisitor(Long visitorId) {
        Map<Long, FeedRules> out = new HashMap<>();
        for (Subscription s : subscriptionRepository.findByVisitorIdOrderByTopicAscCreatedAtAsc(visitorId)) {
            out.put(s.getFeedId(), s.getRules());
        }
        return out;
    }
}
