package com.rss.service;

import com.rss.entity.Article;
import com.rss.entity.FeedRules;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Pure read-time rule pipeline for one subscription's stored articles. No dedup or cap. */
final class MyFeedFilter {

    private MyFeedFilter() {}

    /** A surviving article paired with its cleaned title. The article itself is never modified. */
    record Output(Article article, String displayTitle) {}

    /**
     * Hide_Posts_Group, then Whitelist/Blacklist, then title cleanup. Entries whose cleaned
     * title is blank are dropped. Null rules mean default (unfiltered) rules.
     */
    static List<Output> applyRules(List<Article> articles, FeedRules rules, String effectiveSourceName) {
        List<Output> out = new ArrayList<>();
        if (articles == null) return out;
        FeedRules r = rules == null ? new FeedRules() : rules;
        for (Article a : articles) {
            Instant date = Boolean.FALSE.equals(a.getDateFromFeed()) ? null : Instant.EPOCH;
            RawEntry raw = new RawEntry(a.getTitle(), a.getSummary(), a.getLink(), a.getImageUrl(), date);
            if (!FeedRuleEngine.passesHidePostsGroup(r, raw, Set.of())) continue;
            if (!FeedRuleEngine.passesKeywordLists(r, raw)) continue;
            String title = FeedRuleEngine.cleanTitle(r, effectiveSourceName, a.getTitle());
            if (title == null || title.trim().isEmpty()) continue;
            out.add(new Output(a, title));
        }
        return out;
    }
}
