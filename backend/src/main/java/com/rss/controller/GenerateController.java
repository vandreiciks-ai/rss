package com.rss.controller;

import com.rss.dto.GenerateDtos.CreateGeneratedFeedRequest;
import com.rss.dto.GenerateDtos.FeedChoice;
import com.rss.dto.GenerateDtos.PreviewItem;
import com.rss.dto.GenerateDtos.PreviewResponse;
import com.rss.dto.GenerateDtos.ResolveRequest;
import com.rss.dto.GenerateDtos.ResolveResponse;
import com.rss.dto.MyFeedDtos.MyFeedDto;
import com.rss.entity.Visitor;
import com.rss.feed.FeedApiService;
import com.rss.feed.generator.BlockedSources;
import com.rss.feed.generator.InputResolver;
import com.rss.feed.generator.InputResolver.Resolution;
import com.rss.feed.model.FeedModels.DetectResult;
import com.rss.feed.model.FeedModels.DetectedFeed;
import com.rss.feed.model.FeedModels.FeedEntry;
import com.rss.feed.model.FeedModels.ParsedFeed;
import com.rss.service.FeedService;
import com.rss.service.MyFeedService;
import com.rss.service.RateLimiter;
import com.rss.service.RegionService;
import com.rss.service.TooManyRequestsException;
import com.rss.service.VisitorService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/** Feed generator: turns free-form input into a feed URL, previews it and follows it as a visitor feed. */
@RestController
@RequestMapping("/api/generate")
@Validated
public class GenerateController {

    private final FeedApiService feedApiService;
    private final FeedService feedService;
    private final MyFeedService myFeedService;
    private final VisitorService visitorService;
    private final RegionService regionService;
    private final RateLimiter resolveLimiter;
    private final int previewItems;

    public GenerateController(FeedApiService feedApiService, FeedService feedService,
                              MyFeedService myFeedService, VisitorService visitorService,
                              RegionService regionService,
                              @Value("${rss.generate.resolves-per-hour-per-ip:30}") int resolvesPerHourPerIp,
                              @Value("${rss.generate.preview-items:24}") int previewItems) {
        this.feedApiService = feedApiService;
        this.feedService = feedService;
        this.myFeedService = myFeedService;
        this.visitorService = visitorService;
        this.regionService = regionService;
        this.resolveLimiter = new RateLimiter(resolvesPerHourPerIp, Duration.ofHours(1));
        this.previewItems = Math.max(1, previewItems);
    }

    @PostMapping("/resolve")
    public ResponseEntity<ResolveResponse> resolve(@Valid @RequestBody ResolveRequest body,
                                                   HttpServletRequest request) {
        checkResolveAllowed(request);
        BlockedSources.rejectReddit(body.input());
        // country/lang in the request are still accepted for backward compatibility but ignored.
        Resolution resolution = InputResolver.classify(body.input(), null);
        if (resolution.kind() == InputResolver.InputKind.KEYWORD_SEARCH) {
            throw new IllegalArgumentException(
                    "Paste a website address, a feed URL or a YouTube channel link. Keyword search is not available.");
        }
        if (resolution.kind() == InputResolver.InputKind.SUBREDDIT
                || resolution.kind() == InputResolver.InputKind.REDDIT_USER
                || BlockedSources.isReddit(resolution.detectUrl())
                || BlockedSources.isReddit(resolution.feedUrl())) {
            throw new IllegalArgumentException(BlockedSources.REDDIT_MESSAGE);
        }
        String kind = resolution.kind().name().toLowerCase(Locale.ROOT);

        ResolveResponse result;
        if (resolution.feedUrl() != null) {
            ParsedFeed feed = feedApiService.load(resolution.feedUrl());
            result = ResolveResponse.resolved(resolution.feedUrl(), feed.info().title(), kind);
        } else {
            DetectResult detected = feedApiService.detect(resolution.detectUrl());
            List<DetectedFeed> feeds = detected.allFeeds() == null ? List.of() : detected.allFeeds();
            if (feeds.isEmpty()) {
                result = ResolveResponse.notFound();
            } else if (feeds.size() == 1) {
                DetectedFeed only = feeds.get(0);
                String title = only.title();
                if (title == null || title.isBlank()) {
                    title = detected.title();
                }
                if (title == null || title.isBlank()) {
                    title = feedApiService.load(only.url()).info().title();
                }
                result = ResolveResponse.resolved(only.url(), title, kind);
            } else {
                result = ResolveResponse.choose(feeds.stream()
                        .map(f -> new FeedChoice(f.url(), f.title(), f.type())).toList());
            }
        }
        return noStore(result);
    }

    @GetMapping("/preview")
    public ResponseEntity<PreviewResponse> preview(
            @RequestParam @NotBlank @Size(max = 500) String feedUrl, HttpServletRequest request) {
        requireHttp(feedUrl);
        BlockedSources.rejectReddit(feedUrl);
        checkResolveAllowed(request);
        ParsedFeed feed = feedApiService.load(feedUrl);
        List<PreviewItem> items = feed.entries().stream().limit(previewItems).map(GenerateController::toItem).toList();
        return noStore(new PreviewResponse(feed.info().title(), httpOrNull(feed.info().homepage()), items));
    }

    @PostMapping("/feeds")
    @ResponseStatus(HttpStatus.CREATED)
    public MyFeedDto create(@Valid @RequestBody CreateGeneratedFeedRequest body,
                            HttpServletRequest request, HttpServletResponse response) {
        requireHttp(body.feedUrl());
        BlockedSources.rejectReddit(body.feedUrl());
        myFeedService.checkAddAllowed(regionService.clientIp(request));
        Visitor visitor = visitorService.currentOrCreate(request, response);
        String topic = body.topic();
        if (topic == null || topic.isBlank()) {
            topic = feedService.findOrCreateVisitorFeed(body.feedUrl()).getTitle();
        }
        return myFeedService.addWithUniqueTopic(visitor, body.feedUrl(), topic);
    }

    private void checkResolveAllowed(HttpServletRequest request) {
        if (!resolveLimiter.tryAcquire(regionService.clientIp(request))) {
            throw new TooManyRequestsException("Too many requests from your network. Try again in an hour.");
        }
    }

    private static void requireHttp(String url) {
        String u = url == null ? "" : url.trim().toLowerCase(Locale.ROOT);
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            throw new IllegalArgumentException("Only http and https URLs are allowed");
        }
    }

    private static PreviewItem toItem(FeedEntry e) {
        Instant published = e.timestamp() == null ? null : Instant.ofEpochSecond(e.timestamp());
        String image = e.image() == null ? null : e.image().url();
        return new PreviewItem(e.title(), httpOrNull(e.link()), e.description(), httpOrNull(image), published);
    }

    /** Returns the trimmed value only if it is an http(s) URL; javascript:, data: and the like become null. */
    static String httpOrNull(String url) {
        if (url == null) {
            return null;
        }
        String u = url.trim();
        String lower = u.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") ? u : null;
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
