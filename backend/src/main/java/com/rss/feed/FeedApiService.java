package com.rss.feed;

import com.rss.feed.model.FeedModels.CombineResult;
import com.rss.feed.model.FeedModels.DetectResult;
import com.rss.feed.model.FeedModels.DetectedFeed;
import com.rss.feed.model.FeedModels.FeedEntry;
import com.rss.feed.model.FeedModels.FeedInfo;
import com.rss.feed.model.FeedModels.GetResult;
import com.rss.feed.model.FeedModels.ParsedFeed;
import com.rss.feed.model.FeedModels.ValidateResult;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Implements the parse endpoints described at https://docs.rssapi.net/ (get, validate, feeds, combine). */
@Service
public class FeedApiService {

    private static final int MAX_LIMIT = 1000;
    private static final List<String> COMMON_FEED_PATHS =
            List.of("/feed", "/rss", "/feed.xml", "/rss.xml", "/atom.xml", "/index.xml", "/feed.json");
    private static final Pattern LINK_TAG = Pattern.compile("(?is)<link\\b[^>]*>");
    private static final Pattern TITLE_TAG = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern CHARSET = Pattern.compile("(?i)charset=\"?([\\w.:-]+)");

    private final FeedFetcher fetcher;
    private final FeedParser parser;
    private final TelegramParser telegramParser;
    private final int maxCombineFeeds;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public FeedApiService(FeedFetcher fetcher, FeedParser parser, TelegramParser telegramParser,
                          @Value("${rss.combine.max-feeds:20}") int maxCombineFeeds) {
        this.fetcher = fetcher;
        this.parser = parser;
        this.telegramParser = telegramParser;
        this.maxCombineFeeds = maxCombineFeeds;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }

    /** Fetch and parse one feed without any filtering. */
    public ParsedFeed load(String url) {
        FeedFetcher.FetchResult result = fetcher.fetch(url);
        if (TelegramChannel.isPreviewUrl(url)) {
            return telegramParser.parse(result.body(), url.trim());
        }
        return parser.parse(result.body(), url.trim());
    }

    // ---------------------------------------------------------------- get

    public GetResult get(String url, Integer limit, String search, String sort) {
        boolean asc = parseSort(sort);
        validateLimit(limit);
        ParsedFeed feed = load(url);
        return new GetResult(settings(false, limit, search, sort), feed.info(),
                filter(feed.entries(), limit, search, asc));
    }

    // ---------------------------------------------------------------- validate

    public ValidateResult validate(String url) {
        UrlGuard.validate(url); // a malformed or private URL is an error, not "invalid feed"
        try {
            return new ValidateResult(true, load(url).type());
        } catch (FeedException e) {
            return new ValidateResult(false, null);
        }
    }

    // ---------------------------------------------------------------- combine

    public CombineResult combine(List<String> urls, Integer limit, String search, String sort) {
        boolean asc = parseSort(sort);
        validateLimit(limit);
        List<String> unique = urls == null ? List.of() : urls.stream()
                .filter(u -> u != null && !u.isBlank()).map(String::trim).distinct().toList();
        if (unique.isEmpty()) {
            throw new FeedException("Missing parameter: url[]");
        }
        if (unique.size() > maxCombineFeeds) {
            throw new FeedException("Too many feeds (max " + maxCombineFeeds + ")");
        }

        List<CompletableFuture<ParsedFeed>> futures = unique.stream()
                .map(u -> CompletableFuture.supplyAsync(() -> {
                    try {
                        return load(u);
                    } catch (FeedException e) {
                        throw new FeedException(e.getMessage() + ": " + u, e);
                    }
                }, executor))
                .toList();

        List<FeedInfo> infos = new ArrayList<>();
        List<FeedEntry> entries = new ArrayList<>();
        try {
            for (CompletableFuture<ParsedFeed> f : futures) {
                ParsedFeed feed = f.join();
                infos.add(feed.info());
                entries.addAll(feed.entries());
            }
        } catch (CompletionException e) {
            if (e.getCause() instanceof FeedException fe) throw fe;
            throw new FeedException("Could not load feeds", e);
        }
        return new CombineResult(settings(true, limit, search, sort), infos, filter(entries, limit, search, asc));
    }

    // ---------------------------------------------------------------- feeds (detect)

    public DetectResult detect(String url) {
        URI input = parseUri(url);
        if (input != null) {
            if (TelegramChannel.isPrivateLink(input)) {
                throw new FeedException(TelegramChannel.PRIVATE_LINK_MESSAGE);
            }
            Optional<String> channel = TelegramChannel.channelFromUrl(input);
            if (channel.isPresent()) {
                String preview = TelegramChannel.previewUrl(channel.get());
                ParsedFeed feed = load(preview);
                return new DetectResult(feed.info().title(), List.of(preview),
                        List.of(new DetectedFeed(feed.type(), feed.info().title(), preview)));
            }
        }

        FeedFetcher.FetchResult page = fetcher.fetch(url);
        String pageUrl = page.finalUri().toString();

        // The URL may already be a feed.
        try {
            ParsedFeed feed = parser.parse(page.body(), pageUrl);
            return new DetectResult(feed.info().title(), List.of(pageUrl),
                    List.of(new DetectedFeed(feed.type(), feed.info().title(), pageUrl)));
        } catch (FeedException notAFeed) {
            // fall through to HTML discovery
        }

        String html = new String(page.body(), charsetOf(page.contentType()));
        Matcher titleMatch = TITLE_TAG.matcher(html);
        String pageTitle = titleMatch.find() ? Html.text(titleMatch.group(1)) : null;

        Map<String, DetectedFeed> found = new LinkedHashMap<>();
        Matcher linkTags = LINK_TAG.matcher(html);
        while (linkTags.find()) {
            Map<String, String> attrs = Html.attributes(linkTags.group());
            boolean alternate = Arrays.stream(attrs.getOrDefault("rel", "").toLowerCase(Locale.ROOT).split("\\s+"))
                    .anyMatch("alternate"::equals);
            String type = typeFromMime(attrs.getOrDefault("type", ""));
            String href = Html.resolve(pageUrl, attrs.get("href"));
            if (alternate && type != null && Html.isHttp(href)) {
                String title = attrs.getOrDefault("title", "").isBlank() ? pageTitle : attrs.get("title");
                found.putIfAbsent(href, new DetectedFeed(type, title, href));
            }
        }

        // No <link rel="alternate">: try the usual feed locations on the site.
        if (found.isEmpty()) {
            URI base = page.finalUri();
            String root = base.getScheme() + "://" + base.getRawAuthority();
            List<CompletableFuture<DetectedFeed>> probes = COMMON_FEED_PATHS.stream()
                    .map(path -> CompletableFuture.supplyAsync(() -> probe(root + path), executor))
                    .toList();
            for (CompletableFuture<DetectedFeed> p : probes) {
                DetectedFeed feed = p.join();
                if (feed != null) found.putIfAbsent(feed.url(), feed);
            }
        }

        List<DetectedFeed> all = new ArrayList<>(found.values());
        return new DetectResult(pageTitle, all.stream().map(DetectedFeed::url).toList(), all);
    }

    private static URI parseUri(String url) {
        try {
            return url == null ? null : new URI(url.trim());
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }

    private static Charset charsetOf(String contentType) {
        Matcher m = CHARSET.matcher(contentType == null ? "" : contentType);
        if (m.find()) {
            try {
                return Charset.forName(m.group(1));
            } catch (IllegalArgumentException ignored) {
                // unknown charset, fall back to UTF-8
            }
        }
        return StandardCharsets.UTF_8;
    }

    private DetectedFeed probe(String url) {
        try {
            ParsedFeed feed = load(url);
            return new DetectedFeed(feed.type(), feed.info().title(), url);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String typeFromMime(String mime) {
        String m = mime.toLowerCase(Locale.ROOT).trim();
        if (m.startsWith("application/rss+xml")) return "rss";
        if (m.startsWith("application/atom+xml")) return "atom";
        if (m.startsWith("application/feed+json") || m.startsWith("application/json")) return "json";
        return null;
    }

    // ---------------------------------------------------------------- shared filtering

    private static List<FeedEntry> filter(List<FeedEntry> entries, Integer limit, String search, boolean asc) {
        List<String> terms = search == null ? List.of() : Arrays.stream(search.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).toList();

        // Entries without a date go last in both directions.
        Comparator<FeedEntry> byTime = Comparator.comparing(FeedEntry::timestamp,
                asc ? Comparator.nullsLast(Comparator.<Long>naturalOrder())
                        : Comparator.nullsLast(Comparator.<Long>reverseOrder()));

        return entries.stream()
                .filter(e -> terms.isEmpty() || matches(e, terms))
                .sorted(byTime)
                .limit(limit == null ? Long.MAX_VALUE : limit)
                .toList();
    }

    private static boolean matches(FeedEntry e, List<String> terms) {
        String haystack = ((e.title() == null ? "" : e.title()) + " "
                + (e.description() == null ? "" : e.description())).toLowerCase(Locale.ROOT);
        return terms.stream().anyMatch(haystack::contains);
    }

    private static Map<String, Object> settings(boolean combined, Integer limit, String search, String sort) {
        Map<String, Object> settings = new LinkedHashMap<>();
        if (combined) settings.put("combined", true);
        if (limit != null) settings.put("limit", limit);
        if (search != null && !search.isBlank()) settings.put("search", search);
        if (sort != null && !sort.isBlank()) settings.put("sort", sort.toLowerCase(Locale.ROOT));
        return settings;
    }

    private static boolean parseSort(String sort) {
        if (sort == null || sort.isBlank() || sort.equalsIgnoreCase("desc")) return false;
        if (sort.equalsIgnoreCase("asc")) return true;
        throw new FeedException("Invalid sort value (use asc or desc)");
    }

    private static void validateLimit(Integer limit) {
        if (limit != null && (limit < 1 || limit > MAX_LIMIT)) {
            throw new FeedException("Invalid limit (1-" + MAX_LIMIT + ")");
        }
    }
}
