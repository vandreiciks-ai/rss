package com.rss.service;

import com.rss.dto.FeedDto;
import com.rss.dto.FeedRulesDto;
import com.rss.entity.Article;
import com.rss.entity.Feed;
import com.rss.entity.FeedRules;
import com.rss.feed.FeedApiService;
import com.rss.feed.FeedException;
import com.rss.feed.TelegramChannel;
import com.rss.feed.model.FeedModels.FeedEntry;
import com.rss.feed.model.FeedModels.ParsedFeed;
import com.rss.repository.ArticleRepository;
import com.rss.repository.FeedRepository;
import com.rss.repository.SubscriptionRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/** Manages the reader's feeds and stores their articles. Parsing is done locally by {@link FeedApiService}. */
@Service
public class FeedService {

    private static final Logger log = LoggerFactory.getLogger(FeedService.class);

    private final FeedRepository feedRepository;
    private final ArticleRepository articleRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final FeedApiService feedApi;
    private final FeedRulesLoader rulesLoader;
    private final int retentionDays;

    public FeedService(FeedRepository feedRepository,
                       ArticleRepository articleRepository,
                       SubscriptionRepository subscriptionRepository,
                       FeedApiService feedApi,
                       FeedRulesLoader rulesLoader,
                       @Value("${rss.retention-days:30}") int retentionDays) {
        this.rulesLoader = rulesLoader;
        this.feedRepository = feedRepository;
        this.articleRepository = articleRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.feedApi = feedApi;
        this.retentionDays = retentionDays;
    }

    /** Main feeds only; feeds added by visitors are private. */
    @Transactional(readOnly = true)
    public List<Feed> listFeeds() {
        List<Feed> feeds = feedRepository.findByDefaultFeedTrueOrderByTopicAscTitleAsc();
        // Initialise the lazy rule collections while the session is open (open-in-view is off).
        feeds.forEach(f -> FeedRulesDto.from(f.getRules()));
        return feeds;
    }

    /** The feed as a DTO; rules are read inside the transaction, so this is safe from any thread. */
    /**
     * Makes an existing feed a main feed with the given title and topic. Returns true when
     * something changed. Rules are not touched.
     */
    @Transactional
    public boolean syncDefaultFeed(Long id, String title, String topic) {
        Feed feed = feedRepository.findById(id).orElse(null);
        if (feed == null) return false;
        boolean changed = !feed.isDefaultFeed()
                || !topic.equals(feed.getTopic())
                || !title.equals(feed.getTitle());
        if (changed) {
            feed.setDefaultFeed(true);
            feed.setTitle(title);
            feed.setTopic(topic);
            feedRepository.save(feed);
        }
        return changed;
    }

    @Transactional(readOnly = true)
    public FeedDto feedDto(Long id) {
        return feedRepository.findById(id).map(FeedDto::from)
                .orElseThrow(() -> new NoSuchElementException("Feed not found: " + id));
    }

    @Transactional(readOnly = true)
    public FeedRulesDto getRules(Long id) {
        return FeedRulesDto.from(mainFeedWithRules(id).getRules());
    }

    /** Admin: replace the rules of a main feed. Visitor feeds are not found. */
    @Transactional
    public FeedRulesDto updateRules(Long id, FeedRulesDto dto) {
        if (dto == null) throw new IllegalArgumentException("Rules are required");
        Feed feed = mainFeedWithRules(id);

        FeedRules built = FeedRulesValidation.validateAndBuild(dto, true);

        // Copy onto the managed rules; the setters replace collection contents in place.
        FeedRules r = feed.getRules();
        r.setRequireImage(built.isRequireImage());
        r.setRequireDescription(built.isRequireDescription());
        r.setRequireDate(built.isRequireDate());
        r.setRequireSecureLink(built.isRequireSecureLink());
        r.setHideDuplicateDescriptions(built.isHideDuplicateDescriptions());
        r.setIncludeKeywords(built.getIncludeKeywords());
        r.setExcludeKeywords(built.getExcludeKeywords());
        // Stored as submitted (an empty set stays empty); the getters on FeedRules would expand it to defaults.
        r.setIncludeKeywordFields(dto.includeKeywordFields() == null ? Set.of() : dto.includeKeywordFields());
        r.setExcludeKeywordFields(dto.excludeKeywordFields() == null ? Set.of() : dto.excludeKeywordFields());
        r.setAutoCleanSourceName(built.isAutoCleanSourceName());
        r.setCleanupPatterns(built.getCleanupPatterns());
        feedRepository.save(feed);
        return FeedRulesDto.from(r);
    }

    private Feed mainFeedWithRules(Long id) {
        return feedRepository.findById(id).filter(Feed::isDefaultFeed)
                .orElseThrow(() -> new NoSuchElementException("Feed not found: " + id));
    }

    /** Admin: add a main feed. A URL a visitor already added is promoted to a main feed. */
    public Feed addFeed(String url, String title, String topic) {
        String normalized = normalizeUrl(url);
        Optional<Feed> existing = feedRepository.findByUrl(normalized);
        if (existing.isPresent()) {
            Feed feed = existing.get();
            if (feed.isDefaultFeed()) {
                throw new IllegalStateException("Feed already exists");
            }
            feed.setDefaultFeed(true);
            feed.setTopic(topic.trim());
            if (title != null && !title.isBlank()) feed.setTitle(truncate(title.trim(), 200));
            return feedRepository.save(feed);
        }
        return createFeed(normalized, title, topic.trim(), true);
    }

    /**
     * Visitor: reuse the feed if any visitor or the main list already has this URL (it is fetched once),
     * otherwise validate it and create a private feed.
     */
    public Feed findOrCreateVisitorFeed(String url) {
        String normalized = normalizeUrl(url);
        return feedRepository.findByUrl(normalized)
                .orElseGet(() -> createFeed(normalized, null, VISITOR_TOPIC, false));
    }

    /** Topic stored on visitor-only feeds; never shown, because public queries only use main feeds. */
    static final String VISITOR_TOPIC = "";

    private Feed createFeed(String normalized, String title, String topic, boolean defaultFeed) {
        // Parse once up front: rejects URLs that are not feeds and gives us the real title.
        ParsedFeed parsed = feedApi.load(normalized);

        Feed feed = new Feed();
        feed.setUrl(normalized);
        feed.setTopic(topic);
        feed.setDefaultFeed(defaultFeed);
        String name = title != null && !title.isBlank() ? title.trim()
                : parsed.info().title() != null ? parsed.info().title() : hostOf(normalized);
        feed.setTitle(truncate(name, 200));
        Feed saved;
        try {
            saved = feedRepository.save(feed);
        } catch (DataIntegrityViolationException e) {
            // Someone added the same URL at the same moment.
            return feedRepository.findByUrl(normalized).orElseThrow(() -> e);
        }

        storeEntries(saved, parsed);
        saved.setLastFetchedAt(Instant.now());
        return feedRepository.save(saved);
    }

    private static String normalizeUrl(String url) {
        String normalized = url == null ? "" : url.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("URL is required");
        }
        if (normalized.length() > 500) {
            throw new IllegalArgumentException("URL is too long (max 500 characters)");
        }
        // t.me/x, t.me/s/x and telegram.me/x are one feed: the public preview page.
        try {
            URI uri = new URI(normalized);
            if (TelegramChannel.isPrivateLink(uri)) {
                throw new IllegalArgumentException(TelegramChannel.PRIVATE_LINK_MESSAGE);
            }
            Optional<String> channel = TelegramChannel.channelFromUrl(uri);
            if (channel.isPresent()) {
                return TelegramChannel.previewUrl(channel.get());
            }
        } catch (URISyntaxException ignored) {
            // not a parseable URI: leave as submitted
        }
        return normalized;
    }

    public List<String> detectFeeds(String siteUrl) {
        return feedApi.detect(siteUrl.trim()).feeds();
    }

    /** Admin: remove a main feed. If visitors follow it, it stays as a private feed for them. */
    public void deleteFeed(Long id) {
        Feed feed = feedRepository.findById(id)
                .filter(Feed::isDefaultFeed)
                .orElseThrow(() -> new NoSuchElementException("Feed not found: " + id));
        if (subscriptionRepository.existsByFeedId(id)) {
            feed.setDefaultFeed(false);
            feedRepository.save(feed);
            return;
        }
        deleteFeedAndArticles(id);
    }

    void deleteFeedAndArticles(Long id) {
        articleRepository.deleteByFeedId(id);
        feedRepository.deleteById(id);
    }

    public Feed setEnabled(Long id, boolean enabled) {
        Feed feed = feedRepository.findById(id).filter(Feed::isDefaultFeed)
                .orElseThrow(() -> new NoSuchElementException("Feed not found: " + id));
        feed.setEnabled(enabled);
        return feedRepository.save(feed);
    }

    public Feed refreshFeedById(Long id) {
        Feed feed = feedRepository.findById(id).orElseThrow(() -> new NoSuchElementException("Feed not found: " + id));
        refreshFeed(feed);
        return feed;
    }

    public void refreshAll() {
        List<Feed> feeds = feedRepository.findFeedsToRefresh();
        log.info("Refreshing {} followed feeds", feeds.size());
        feeds.forEach(this::refreshFeed);
        long removed = articleRepository.deleteByPublishedAtBefore(Instant.now().minus(retentionDays, ChronoUnit.DAYS));
        if (removed > 0) {
            log.info("Removed {} expired articles", removed);
        }
    }

    public int refreshFeed(Feed feed) {
        int added = 0;
        try {
            added = storeEntries(feed, feedApi.load(feed.getUrl()));
            feed.setLastError(null);
            log.debug("Feed '{}' refreshed, {} new articles", feed.getTitle(), added);
        } catch (FeedException e) {
            log.warn("Failed to refresh feed '{}': {}", feed.getUrl(), e.getMessage());
            feed.setLastError(truncate(e.getMessage(), 500));
        } catch (RuntimeException e) {
            log.error("Unexpected error refreshing feed '{}'", feed.getUrl(), e);
            feed.setLastError(truncate(e.getClass().getSimpleName() + ": " + e.getMessage(), 500));
        }
        feed.setLastFetchedAt(Instant.now());
        feedRepository.save(feed);
        return added;
    }

    /**
     * Saves entries that are not stored yet; returns how many were added. Entries older than the
     * retention period are skipped, otherwise they would be re-inserted on every refresh and deleted again.
     */
    private int storeEntries(Feed feed, ParsedFeed parsed) {
        Instant cutoff = Instant.now().minus(retentionDays, ChronoUnit.DAYS);
        // Rules are loaded as a detached snapshot in their own transaction: this runs on the scheduler
        // thread without one, so the lazy collections of the passed-in feed are not readable.
        FeedRules rules;
        try {
            rules = rulesLoader.loadOrDefault(feed.getId());
        } catch (RuntimeException e) {
            log.warn("Could not load rules for feed '{}', refreshing without rules: {}", feed.getUrl(), e.getMessage());
            rules = new FeedRules();
        }
        Set<String> existingDescriptions = rules.isHideDuplicateDescriptions()
                ? loadNormalizedDescriptions(feed, cutoff) : Set.of();
        Map<String, Article> byUid = new LinkedHashMap<>();
        for (FeedEntry entry : parsed.entries()) {
            Article article = toArticle(feed, entry, rules, existingDescriptions);
            if (article != null && article.getPublishedAt().isAfter(cutoff)) {
                byUid.putIfAbsent(article.getUid(), article);
            }
        }
        if (byUid.isEmpty()) {
            return 0;
        }
        Set<String> existing = Set.copyOf(articleRepository.findExistingUids(feed.getId(), byUid.keySet()));
        List<Article> fresh = byUid.values().stream().filter(a -> !existing.contains(a.getUid())).toList();
        articleRepository.saveAll(fresh);
        return fresh.size();
    }

    /**
     * Normalized descriptions of the feed's stored articles within the retention period. Fails open:
     * when the load fails the duplicate-description check is skipped for this call.
     */
    private Set<String> loadNormalizedDescriptions(Feed feed, Instant cutoff) {
        if (feed.getId() == null) return Set.of();
        try {
            Set<String> out = new HashSet<>();
            for (String summary : articleRepository.findSummariesByFeedSince(feed.getId(), cutoff)) {
                String norm = FeedRuleEngine.normalizeDescription(summary);
                if (!norm.isEmpty()) out.add(norm);
            }
            return out;
        } catch (RuntimeException e) {
            log.warn("Could not load existing descriptions for feed '{}', skipping duplicate-description check: {}",
                    feed.getUrl(), e.getMessage());
            return Set.of();
        }
    }

    /**
     * Order: Hide_Posts_Group on the entry as received, link cleanup, Whitelist/Blacklist on the raw entry,
     * title cleanup, skip on blank title.
     */
    private Article toArticle(Feed feed, FeedEntry entry, FeedRules rules, Set<String> existingDescriptions) {
        String rawTitle = entry.title() == null ? "" : entry.title().trim();
        String originalLink = entry.link() == null ? "" : entry.link().trim();
        String rawImage = entry.image() == null ? null : entry.image().url();
        Instant rawPublished = entry.timestamp() == null ? null : Instant.ofEpochSecond(entry.timestamp());

        // Stored summaries are truncated, so compare against the truncated form of the received one.
        RawEntry hideView = new RawEntry(entry.title(), truncate(entry.description(), 600), entry.link(),
                rawImage, rawPublished);
        if (!FeedRuleEngine.passesHidePostsGroup(rules, hideView, existingDescriptions)) {
            return null;
        }
        if (rawTitle.isBlank() || !isHttp(originalLink)) {
            return null;
        }
        RawEntry raw = new RawEntry(entry.title(), entry.description(), entry.link(), rawImage, rawPublished);
        if (!FeedRuleEngine.passesKeywordLists(rules, raw)) {
            return null;
        }
        String title = FeedRuleEngine.cleanTitle(rules, feed.getTitle(), rawTitle);
        if (title.isBlank()) {
            return null;
        }
        // uid is derived from the guid or the ORIGINAL link, so cleanup never changes article identity.
        String key = entry.guid() != null && !entry.guid().isBlank() ? entry.guid() : originalLink;
        String cleaned = com.rss.feed.LinkCleaner.stripTrackingParams(originalLink);
        String link = cleaned == null ? originalLink : cleaned;
        if (!isHttp(link)) {
            return null;
        }
        Instant now = Instant.now();
        Instant published = entry.timestamp() == null ? now : Instant.ofEpochSecond(entry.timestamp());
        String imageUrl = entry.image() == null ? null : entry.image().url();

        Article article = new Article();
        article.setFeedId(feed.getId());
        article.setUid(sha256(key));
        article.setTitle(truncate(title, 500));
        article.setLink(truncate(link, 2000));
        article.setImageUrl(imageUrl != null && isHttp(imageUrl) && imageUrl.length() <= 2000 ? imageUrl : null);
        article.setSummary(truncate(entry.description(), 600));
        article.setSourceName(feed.getTitle());
        article.setSourceDomain(hostOf(link));
        article.setTopic(feed.getTopic());
        // Some feeds publish dates in the future; clamp so they do not stick to the top.
        article.setPublishedAt(published.isAfter(now) ? now : published);
        article.setDateFromFeed(entry.timestamp() != null);
        return article;
    }

    private static boolean isHttp(String url) {
        String lower = url.toLowerCase();
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private static String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? url : host;
        } catch (IllegalArgumentException e) {
            return url;
        }
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max - 1) + "\u2026";
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
