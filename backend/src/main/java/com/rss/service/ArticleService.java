package com.rss.service;

import com.rss.dto.ArticleDto;
import com.rss.dto.SectionDto;
import com.rss.entity.Article;
import com.rss.entity.Feed;
import com.rss.repository.ArticleRepository;
import com.rss.repository.FeedRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntFunction;
import java.util.function.Predicate;

@Service
public class ArticleService {

    private final ArticleRepository articleRepository;
    private final FeedRepository feedRepository;
    private final double dedupThreshold;
    private final int maxPerSource;
    private final Map<String, KeywordTopics.Definition> keywordTopics;

    private static final Logger log = LoggerFactory.getLogger(ArticleService.class);
    private static final int DEFAULT_MAX_PER_SOURCE = 2;
    /** Section rows read per requested card, so the cap and duplicate removal can still leave a full section. */
    private static final int SECTION_POOL_FACTOR = 5;

    public ArticleService(ArticleRepository articleRepository, FeedRepository feedRepository,
                          @Value("${rss.dedup.threshold:0.8}") double dedupThreshold,
                          @Value("${rss.section.max-per-source:2}") int maxPerSource) {
        this.articleRepository = articleRepository;
        this.feedRepository = feedRepository;
        this.dedupThreshold = dedupThreshold;
        // Same validation as RefreshScheduler (which fails startup on collisions); kept local to avoid a dependency.
        Map<String, KeywordTopics.Definition> defs = new LinkedHashMap<>();
        for (KeywordTopics.Definition d : KeywordTopics.validate(KeywordTopics.ALL, DefaultFeeds.TOPIC_ORDER)) {
            defs.put(d.name(), d);
        }
        this.keywordTopics = defs;
        if (maxPerSource < 1) {
            log.warn("rss.section.max-per-source={} is below 1; using default {}", maxPerSource, DEFAULT_MAX_PER_SOURCE);
            this.maxPerSource = DEFAULT_MAX_PER_SOURCE;
        } else {
            this.maxPerSource = maxPerSource;
        }
    }

    /**
     * One section per topic, in {@link #topics()} order. Near-duplicate titles are removed within each
     * section; empty keyword-topic sections are left out. {@code regional} only marks built-in country topics.
     */
    public List<SectionDto> allSections(int limit) {
        return topics().stream()
                .map(topic -> new SectionDto(topic,
                        sectionArticles(topic, limit),
                        DefaultFeeds.regionOf(topic).isPresent()))
                .filter(s -> !s.articles().isEmpty() || !keywordTopics.containsKey(s.topic()))
                .toList();
    }

    /**
     * One section: ranked rows (image first, newest first), near-duplicates removed, then at most
     * {@code maxPerSource} per source, trimmed to {@code limit}. A larger pool than {@code limit} is read
     * so that slots freed by the cap can be filled from other sources.
     */
    private List<ArticleDto> sectionArticles(String topic, int limit) {
        int pool = (int) Math.min((long) limit * SECTION_POOL_FACTOR, Integer.MAX_VALUE);
        KeywordTopics.Definition keyword = keywordTopics.get(topic);
        List<Article> rows;
        if (keyword == null) {
            rows = articleRepository.findForSection(topic, PageRequest.of(0, pool));
        } else if (keyword.sourceTopics().isEmpty() || pool < 1) {
            rows = List.of();
        } else {
            // Keyword matching happens here, so read source rows chunk by chunk until the pool is full.
            rows = new ArrayList<>();
            for (int p = 0; rows.size() < pool; p++) {
                List<Article> chunk = articleRepository.findForSectionByTopics(
                        keyword.sourceTopics(), PageRequest.of(p, pool));
                for (Article a : chunk) {
                    if (matches(keyword, a) && rows.size() < pool) rows.add(a);
                }
                if (chunk.size() < pool) break;
            }
        }
        List<Article> ranked = Deduplicator.removeNearDuplicates(rows, dedupThreshold);
        List<Article> capped = SourceCapSelector.capPerSource(ranked, maxPerSource);
        return capped.stream().limit(limit).map(ArticleDto::from).toList();
    }

    /** Topic page: every article in the topic from all its sources, newest first, one page at a time. */
    public List<ArticleDto> articles(String topic, int page, int size) {
        KeywordTopics.Definition keyword = keywordTopics.get(topic);
        if (keyword == null) {
            return dedupPage(p -> articleRepository.findTopicPage(topic, PageRequest.of(p, size)), page, size);
        }
        if (keyword.sourceTopics().isEmpty()) return List.of();
        return dedupPage(p -> articleRepository.findTopicsPage(keyword.sourceTopics(), PageRequest.of(p, size)),
                a -> matches(keyword, a), page, size);
    }

    /**
     * Publication time of the newest article matching a keyword topic, or empty when the topic is not a
     * keyword topic or nothing matches. Rows are read newest first, so the scan stops at the first match.
     */
    public java.util.Optional<java.time.Instant> newestForTopic(String topic) {
        KeywordTopics.Definition keyword = keywordTopics.get(topic);
        if (keyword == null || keyword.sourceTopics().isEmpty()) return java.util.Optional.empty();
        final int chunk = 200;
        for (int p = 0; ; p++) {
            List<Article> rows = articleRepository.findTopicsPage(keyword.sourceTopics(), PageRequest.of(p, chunk));
            for (Article a : rows) {
                if (matches(keyword, a) && a.getPublishedAt() != null) {
                    return java.util.Optional.of(a.getPublishedAt());
                }
            }
            if (rows.size() < chunk) return java.util.Optional.empty();
        }
    }

    public boolean isKeywordTopic(String topic) {
        return keywordTopics.containsKey(topic);
    }

    private static boolean matches(KeywordTopics.Definition keyword, Article a) {
        for (String k : keyword.keywords()) {
            if (FeedRuleEngine.containsKeyword(a.getTitle(), k) || FeedRuleEngine.containsKeyword(a.getSummary(), k)) {
                return true;
            }
        }
        return false;
    }

    /** Source page: every article from one source across all topics, newest first. */
    public List<ArticleDto> articlesFromSource(String source, int page, int size) {
        return dedupPage(p -> articleRepository.findSourcePage(source, PageRequest.of(p, size)), page, size);
    }

    /**
     * Builds page {@code page} of the duplicate-free stream of one topic or source. Rows are fetched
     * {@code size} at a time from the start, so duplicates are removed against earlier pages too, until
     * the requested page is full or the repository has no more rows.
     */
    private List<ArticleDto> dedupPage(IntFunction<List<Article>> fetch, int page, int size) {
        return dedupPage(fetch, a -> true, page, size);
    }

    /** As above, but only rows accepted by {@code filter} count; fetching continues past rejected rows. */
    private List<ArticleDto> dedupPage(IntFunction<List<Article>> fetch, Predicate<Article> filter,
                                       int page, int size) {
        long from = (long) page * size;
        long needed = from + size;
        List<Article> all = new ArrayList<>();
        for (int p = 0; ; p++) {
            List<Article> rows = fetch.apply(p);
            for (Article a : rows) {
                if (filter.test(a)) all.add(a);
            }
            List<Article> kept = Deduplicator.removeNearDuplicates(all, dedupThreshold);
            if (kept.size() >= needed || rows.size() < size) {
                if (kept.size() <= from) return List.of();
                return kept.subList((int) from, (int) Math.min(kept.size(), needed)).stream()
                        .map(ArticleDto::from).toList();
            }
        }
    }

    /** Built-in topics in their fixed order first, then topics you added, alphabetically. */
    public List<String> topics() {
        Comparator<String> byDefaultOrder = Comparator.comparingInt(t -> {
            int i = DefaultFeeds.TOPIC_ORDER.indexOf(t);
            return i < 0 ? Integer.MAX_VALUE : i;
        });
        List<String> result = new ArrayList<>(feedRepository.findByEnabledTrueAndDefaultFeedTrue().stream()
                .map(Feed::getTopic)
                .filter(Objects::nonNull)
                .distinct()
                .sorted(byDefaultOrder.thenComparing(String.CASE_INSENSITIVE_ORDER))
                .toList());
        for (String name : keywordTopics.keySet()) {
            if (!result.contains(name)) result.add(name);
        }
        return result;
    }
}
