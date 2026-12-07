package com.rss.service;

import com.rss.dto.ArticleDto;
import com.rss.dto.MyFeedDtos.MyFeedDto;
import com.rss.dto.MyFeedDtos.PlanDto;
import com.rss.dto.FeedRulesDto;
import com.rss.dto.SectionDto;
import com.rss.entity.Article;
import com.rss.entity.Feed;
import com.rss.entity.FeedRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.HashMap;
import com.rss.entity.Subscription;
import com.rss.entity.Visitor;
import com.rss.repository.ArticleRepository;
import com.rss.repository.FeedRepository;
import com.rss.repository.SubscriptionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** A visitor's own feeds: add, remove, list, and read their articles. */
@Service
public class MyFeedService {

    public static final String DEFAULT_TOPIC = "My feeds";
    private static final int MAX_TOPIC_LENGTH = 100;

    private final SubscriptionRepository subscriptionRepository;
    private final FeedRepository feedRepository;
    private final ArticleRepository articleRepository;
    private final FeedService feedService;
    private final int maxFeedsPerVisitor;
    private final RateLimiter addLimiter;
    private final SubscriptionRulesLoader rulesLoader;
    private final double dedupThreshold;
    private final int maxPerSource;
    private final int maxScanRows;

    private static final Logger log = LoggerFactory.getLogger(MyFeedService.class);
    private static final int DEFAULT_MAX_PER_SOURCE = 2;
    private static final int DEFAULT_MAX_SCAN_ROWS = 500;
    /** Section rows read per requested card, so rules, duplicate removal and the cap can still leave a full section. */
    private static final int SECTION_POOL_FACTOR = 5;

    public MyFeedService(SubscriptionRepository subscriptionRepository,
                         FeedRepository feedRepository,
                         ArticleRepository articleRepository,
                         FeedService feedService,
                         SubscriptionRulesLoader rulesLoader,
                         @Value("${rss.visitor.max-feeds:10}") int maxFeedsPerVisitor,
                         @Value("${rss.visitor.adds-per-hour-per-ip:10}") int addsPerHourPerIp,
                         @Value("${rss.dedup.threshold:0.8}") double dedupThreshold,
                         @Value("${rss.section.max-per-source:2}") int maxPerSource,
                         @Value("${rss.myfeeds.max-scan-rows:500}") int maxScanRows) {
        this.rulesLoader = rulesLoader;
        this.dedupThreshold = dedupThreshold;
        if (maxPerSource < 1) {
            log.warn("rss.section.max-per-source={} is below 1; using default {}", maxPerSource, DEFAULT_MAX_PER_SOURCE);
            this.maxPerSource = DEFAULT_MAX_PER_SOURCE;
        } else {
            this.maxPerSource = maxPerSource;
        }
        if (maxScanRows < 1) {
            log.warn("rss.myfeeds.max-scan-rows={} is below 1; using default {}", maxScanRows, DEFAULT_MAX_SCAN_ROWS);
            this.maxScanRows = DEFAULT_MAX_SCAN_ROWS;
        } else {
            this.maxScanRows = maxScanRows;
        }
        this.subscriptionRepository = subscriptionRepository;
        this.feedRepository = feedRepository;
        this.articleRepository = articleRepository;
        this.feedService = feedService;
        this.maxFeedsPerVisitor = maxFeedsPerVisitor;
        this.addLimiter = new RateLimiter(addsPerHourPerIp, Duration.ofHours(1));
    }

    /** Checks the per-IP limit before anything is created or fetched. */
    public void checkAddAllowed(String clientIp) {
        if (!addLimiter.tryAcquire(clientIp)) {
            throw new TooManyRequestsException("Too many feeds added from your network. Try again in an hour.");
        }
    }

    /** Free plan usage. Never creates a visitor: without one, nothing is used. */
    public PlanDto plan(Optional<Visitor> visitor) {
        int used = visitor.map(v -> (int) subscriptionRepository.countByVisitorId(v.getId())).orElse(0);
        return new PlanDto("free", maxFeedsPerVisitor, used);
    }

    public MyFeedDto add(Visitor visitor, String url, String title, String topic) {
        if (subscriptionRepository.countByVisitorId(visitor.getId()) >= maxFeedsPerVisitor) {
            throw new FeedLimitException(maxFeedsPerVisitor);
        }
        Feed feed = feedService.findOrCreateVisitorFeed(url);
        if (subscriptionRepository.findByVisitorIdAndFeedId(visitor.getId(), feed.getId()).isPresent()) {
            throw new IllegalStateException("You already follow this feed");
        }
        Subscription s = new Subscription();
        s.setVisitorId(visitor.getId());
        s.setFeedId(feed.getId());
        s.setTitle(blankToNull(title));
        s.setTopic(topic == null || topic.isBlank() ? DEFAULT_TOPIC : topic.trim());
        s.setCreatedAt(Instant.now());
        // New feeds go last. Older rows without an order are numbered first, so they keep their place above it.
        List<Subscription> existing = new ArrayList<>(
                subscriptionRepository.findByVisitorIdOrderByTopicAscCreatedAtAsc(visitor.getId()));
        existing.sort(VISITOR_ORDER);
        if (existing.stream().anyMatch(e -> e.getSortOrder() == null)) {
            for (int i = 0; i < existing.size(); i++) {
                existing.get(i).setSortOrder(i + 1);
            }
            subscriptionRepository.saveAll(existing);
        }
        int maxOrder = existing.stream().mapToInt(e -> e.getSortOrder() == null ? 0 : e.getSortOrder()).max().orElse(0);
        s.setSortOrder(maxOrder + 1);
        return toDto(subscriptionRepository.save(s), feed);
    }

    /**
     * Follows the feed under a topic no other subscription of the visitor uses ("Name", "Name (2)", ...).
     * If the visitor already follows this feed, the existing subscription is returned unchanged.
     */
    public MyFeedDto addWithUniqueTopic(Visitor visitor, String url, String desiredTopic) {
        Feed feed = feedService.findOrCreateVisitorFeed(url);
        Optional<Subscription> existing = subscriptionRepository.findByVisitorIdAndFeedId(visitor.getId(), feed.getId());
        if (existing.isPresent()) {
            return toDto(existing.get(), feed);
        }
        Set<String> topics = subscriptionRepository.findByVisitorIdOrderByTopicAscCreatedAtAsc(visitor.getId())
                .stream().map(Subscription::getTopic).collect(Collectors.toSet());
        return add(visitor, url, null, uniqueTopic(topics, desiredTopic));
    }

    static String uniqueTopic(Set<String> existingTopics, String desired) {
        String base = desired == null || desired.isBlank() ? DEFAULT_TOPIC : desired.trim();
        if (base.length() > MAX_TOPIC_LENGTH) {
            base = base.substring(0, MAX_TOPIC_LENGTH).trim();
        }
        if (!existingTopics.contains(base)) {
            return base;
        }
        for (int n = 2; ; n++) {
            String suffix = " (" + n + ")";
            String stem = base.length() + suffix.length() > MAX_TOPIC_LENGTH
                    ? base.substring(0, MAX_TOPIC_LENGTH - suffix.length()).trim() : base;
            String candidate = stem + suffix;
            if (!existingTopics.contains(candidate)) {
                return candidate;
            }
        }
    }

    public void remove(Visitor visitor, Long feedId) {
        Subscription s = subscriptionRepository.findByVisitorIdAndFeedId(visitor.getId(), feedId)
                .orElseThrow(() -> new NoSuchElementException("You don't follow this feed"));
        subscriptionRepository.delete(s);
        // A visitor-only feed nobody follows any more is removed by the daily cleanup.
    }

    public FeedRulesDto getRules(Visitor visitor, Long feedId) {
        return FeedRulesDto.from(findSubscription(visitor, feedId).getRules());
    }

    /** Replaces the rules with a new instance so Hibernate sees the converted value change. */
    public FeedRulesDto updateRules(Visitor visitor, Long feedId, FeedRulesDto dto) {
        Subscription s = findSubscription(visitor, feedId);
        FeedRules built = FeedRulesValidation.validateAndBuild(dto, false);
        s.setRules(built);
        subscriptionRepository.save(s);
        return FeedRulesDto.from(built);
    }

    private Subscription findSubscription(Visitor visitor, Long feedId) {
        return subscriptionRepository.findByVisitorIdAndFeedId(visitor.getId(), feedId)
                .orElseThrow(() -> new NoSuchElementException("You don't follow this feed"));
    }

    /** The visitor's own order: sortOrder, then creation time, then id; unset values last. */
    static final Comparator<Subscription> VISITOR_ORDER = Comparator
            .comparing(Subscription::getSortOrder, Comparator.nullsLast(Comparator.<Integer>naturalOrder()))
            .thenComparing(Subscription::getCreatedAt, Comparator.nullsLast(Comparator.<Instant>naturalOrder()))
            .thenComparing(Subscription::getId, Comparator.nullsLast(Comparator.<Long>naturalOrder()));

    /**
     * Subscriptions whose feed id is in {@code feedIds}, in that order (unknown ids and duplicates skipped),
     * followed by the remaining ones in {@link #VISITOR_ORDER}. Returns a new list.
     */
    static List<Subscription> applyOrder(List<Subscription> current, List<Long> feedIds) {
        Map<Long, Subscription> byFeed = new HashMap<>();
        for (Subscription s : current) {
            byFeed.putIfAbsent(s.getFeedId(), s);
        }
        List<Subscription> out = new ArrayList<>(current.size());
        Set<Long> used = new HashSet<>();
        for (Long id : feedIds) {
            Subscription s = id == null ? null : byFeed.get(id);
            if (s != null && used.add(id)) {
                out.add(s);
            }
        }
        List<Subscription> rest = new ArrayList<>();
        for (Subscription s : current) {
            if (!used.contains(s.getFeedId())) {
                rest.add(s);
            }
        }
        rest.sort(VISITOR_ORDER);
        out.addAll(rest);
        return out;
    }

    /** Saves the visitor's order of feeds (1..n) and returns the feeds in that order. */
    @Transactional
    public List<MyFeedDto> reorder(Visitor visitor, List<Long> feedIds) {
        if (feedIds == null || feedIds.size() > 1000) {
            throw new IllegalArgumentException("feedIds is required");
        }
        List<Subscription> ordered = applyOrder(
                subscriptionRepository.findByVisitorIdOrderByTopicAscCreatedAtAsc(visitor.getId()), feedIds);
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setSortOrder(i + 1);
        }
        subscriptionRepository.saveAll(ordered);
        return list(visitor);
    }

    public List<MyFeedDto> list(Visitor visitor) {
        List<Subscription> subs = new ArrayList<>(
                subscriptionRepository.findByVisitorIdOrderByTopicAscCreatedAtAsc(visitor.getId()));
        subs.sort(VISITOR_ORDER);
        Map<Long, Feed> feeds = feedsById(subs);
        return subs.stream()
                .filter(s -> feeds.containsKey(s.getFeedId()))
                .map(s -> toDto(s, feeds.get(s.getFeedId())))
                .toList();
    }

    /** One section per topic the visitor chose, newest articles with images first. */
    public List<SectionDto> sections(Visitor visitor, int limit) {
        List<Subscription> subs = new ArrayList<>(
                subscriptionRepository.findByVisitorIdOrderByTopicAscCreatedAtAsc(visitor.getId()));
        subs.sort(VISITOR_ORDER);
        Map<Long, Feed> feeds = feedsById(subs);
        Map<String, List<Subscription>> byTopic = subs.stream()
                .collect(Collectors.groupingBy(Subscription::getTopic, LinkedHashMap::new, Collectors.toList()));

        Map<Long, FeedRules> rules = rulesLoader.loadByVisitor(visitor.getId());
        int pool = (int) Math.min((long) limit * SECTION_POOL_FACTOR, Integer.MAX_VALUE);

        List<SectionDto> sections = new ArrayList<>();
        byTopic.forEach((topic, topicSubs) -> {
            Map<Long, Subscription> byFeed = topicSubs.stream()
                    .collect(Collectors.toMap(Subscription::getFeedId, Function.identity()));
            List<Article> rows = articleRepository.findSectionByFeeds(byFeed.keySet(), PageRequest.of(0, pool));
            List<Rendered> filtered = filterRows(rows, byFeed, feeds, rules);
            List<Rendered> deduped = Deduplicator.removeNearDuplicates(filtered, dedupThreshold,
                    r -> r.output().displayTitle());
            List<ArticleDto> articles = capPerSourceSoft(deduped, maxPerSource, limit).stream()
                    .map(Rendered::dto)
                    .toList();
            sections.add(new SectionDto(topic, articles));
        });
        return sections;
    }

    /** An article that passed the rules, with its cleaned title and visitor-facing DTO. */
    private record Rendered(MyFeedFilter.Output output, ArticleDto dto) {}

    /** Applies each row's own subscription rules, keeping the input order. */
    private List<Rendered> filterRows(List<Article> rows, Map<Long, Subscription> byFeed, Map<Long, Feed> feeds,
                                      Map<Long, FeedRules> rules) {
        List<Rendered> out = new ArrayList<>();
        for (Article a : rows) {
            Subscription s = byFeed.get(a.getFeedId());
            if (s == null) continue;
            ArticleDto personal = personalize(ArticleDto.from(a), s, feeds);
            FeedRules r = rules.getOrDefault(a.getFeedId(), new FeedRules());
            List<MyFeedFilter.Output> res = MyFeedFilter.applyRules(List.of(a), r, personal.sourceName());
            if (res.isEmpty()) continue;
            MyFeedFilter.Output o = res.get(0);
            out.add(new Rendered(o, personal.withTitle(o.displayTitle())));
        }
        return out;
    }

    /**
     * Soft per-source cap, counting by the visitor-facing source name. Pass 1 takes items in rank order
     * while each source has fewer than {@code max} kept items. If fewer than {@code limit} were taken,
     * the skipped items fill the remaining slots in rank order, so a single-source topic still fills
     * its section. The result keeps the original rank order and has at most {@code limit} items.
     */
    private static List<Rendered> capPerSourceSoft(List<Rendered> ranked, int max, int limit) {
        List<Integer> selected = new ArrayList<>();
        List<Integer> skipped = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < ranked.size(); i++) {
            String source = ranked.get(i).dto().sourceName();
            int n = counts.getOrDefault(source, 0);
            if (n < max && selected.size() < limit) {
                counts.put(source, n + 1);
                selected.add(i);
            } else {
                skipped.add(i);
            }
        }
        for (int i = 0; i < skipped.size() && selected.size() < limit; i++) {
            selected.add(skipped.get(i));
        }
        selected.sort(null);
        List<Rendered> out = new ArrayList<>(selected.size());
        for (int i : selected) {
            out.add(ranked.get(i));
        }
        return out;
    }

    /** Newest first, filtered to one of the visitor's topics or one feed (or all when both are null). */
    public List<ArticleDto> articles(Visitor visitor, String topic, Long feedId, int page, int size) {
        List<Subscription> subs = subscriptionRepository.findByVisitorIdOrderByTopicAscCreatedAtAsc(visitor.getId())
                .stream()
                .filter(s -> topic == null || topic.isBlank() || s.getTopic().equals(topic))
                .filter(s -> feedId == null || s.getFeedId().equals(feedId))
                .toList();
        if (subs.isEmpty()) {
            return List.of();
        }
        Map<Long, Feed> feeds = feedsById(subs);
        Map<Long, Subscription> byFeed = subs.stream()
                .collect(Collectors.toMap(Subscription::getFeedId, Function.identity()));
        if (size < 1 || page < 0) {
            return List.of();
        }
        Map<Long, FeedRules> rules = rulesLoader.loadByVisitor(visitor.getId());
        long from = (long) page * size;
        long needed = from + size;
        List<Rendered> all = new ArrayList<>();
        long scanned = 0;
        for (int p = 0; ; p++) {
            List<Article> rows = articleRepository.findByFeeds(byFeed.keySet(), PageRequest.of(p, size));
            scanned += rows.size();
            all.addAll(filterRows(rows, byFeed, feeds, rules));
            List<Rendered> kept = Deduplicator.removeNearDuplicates(all, dedupThreshold,
                    r -> r.output().displayTitle());
            if (kept.size() >= needed || rows.size() < size || scanned >= maxScanRows) {
                if (kept.size() <= from) return List.of();
                return kept.subList((int) from, (int) Math.min(kept.size(), needed)).stream()
                        .map(Rendered::dto).toList();
            }
        }
    }

    private static ArticleDto personalize(ArticleDto a, Subscription s, Map<Long, Feed> feeds) {
        Feed feed = feeds.get(s.getFeedId());
        String source = s.getTitle() != null ? s.getTitle() : feed != null ? feed.getTitle() : a.sourceName();
        return a.withSourceAndTopic(source, s.getTopic());
    }

    private Map<Long, Feed> feedsById(List<Subscription> subs) {
        return feedRepository.findAllById(subs.stream().map(Subscription::getFeedId).toList()).stream()
                .collect(Collectors.toMap(Feed::getId, Function.identity()));
    }

    private static MyFeedDto toDto(Subscription s, Feed feed) {
        return new MyFeedDto(feed.getId(), feed.getUrl(),
                s.getTitle() != null ? s.getTitle() : feed.getTitle(),
                s.getTopic(), feed.getLastFetchedAt(), feed.getLastError());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
