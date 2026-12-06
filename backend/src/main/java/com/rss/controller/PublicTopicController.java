package com.rss.controller;

import com.rss.dto.ArticleDto;
import com.rss.entity.Visitor;
import com.rss.feed.FeedRenderer;
import com.rss.feed.RenderItem;
import com.rss.repository.VisitorRepository;
import com.rss.service.MyFeedService;
import com.rss.service.RateLimiter;
import com.rss.service.RegionService;
import com.rss.service.TopicLinkService;
import com.rss.service.TopicLinkService.ResolvedTopic;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Public, cookie-less feed documents of a visitor's topic at /f/{token}.xml, .atom and .json.
 * The token is the only credential. Never sets a cookie and never creates a visitor.
 */
@RestController
public class PublicTopicController {

    private static final MediaType RSS = MediaType.parseMediaType("application/rss+xml; charset=utf-8");
    private static final MediaType ATOM = MediaType.parseMediaType("application/atom+xml; charset=utf-8");
    private static final MediaType JSON_FEED = MediaType.parseMediaType("application/feed+json; charset=utf-8");

    private final TopicLinkService topicLinkService;
    private final MyFeedService myFeedService;
    private final VisitorRepository visitorRepository;
    private final RegionService regionService;
    private final RateLimiter ipLimiter;
    private final RateLimiter tokenLimiter;
    private final int maxItems;
    private final long cacheSeconds;
    private final String configuredBaseUrl;

    public PublicTopicController(TopicLinkService topicLinkService, MyFeedService myFeedService,
                                 VisitorRepository visitorRepository, RegionService regionService,
                                 @Value("${rss.public.requests-per-minute-per-ip:60}") int perIp,
                                 @Value("${rss.public.requests-per-minute-per-token:120}") int perToken,
                                 @Value("${rss.public.max-items:50}") int maxItems,
                                 @Value("${rss.public.cache-seconds:300}") long cacheSeconds,
                                 @Value("${rss.site.base-url:}") String configuredBaseUrl) {
        this.topicLinkService = topicLinkService;
        this.myFeedService = myFeedService;
        this.visitorRepository = visitorRepository;
        this.regionService = regionService;
        this.ipLimiter = new RateLimiter(perIp, Duration.ofMinutes(1));
        this.tokenLimiter = new RateLimiter(perToken, Duration.ofMinutes(1));
        this.maxItems = Math.max(1, maxItems);
        this.cacheSeconds = Math.max(0, cacheSeconds);
        this.configuredBaseUrl = configuredBaseUrl;
    }

    @GetMapping("/f/{token}.xml")
    public ResponseEntity<String> rss(@PathVariable String token, HttpServletRequest request, WebRequest web) {
        return serve(token, ".xml", RSS, FeedRenderer::rss, request, web);
    }

    @GetMapping("/f/{token}.atom")
    public ResponseEntity<String> atom(@PathVariable String token, HttpServletRequest request, WebRequest web) {
        return serve(token, ".atom", ATOM, FeedRenderer::atom, request, web);
    }

    @GetMapping("/f/{token}.json")
    public ResponseEntity<String> json(@PathVariable String token, HttpServletRequest request, WebRequest web) {
        return serve(token, ".json", JSON_FEED, FeedRenderer::json, request, web);
    }

    @FunctionalInterface
    private interface Renderer {
        String render(String title, String selfUrl, String siteUrl, List<RenderItem> items);
    }

    private ResponseEntity<String> serve(String token, String extension, MediaType type, Renderer renderer,
                                         HttpServletRequest request, WebRequest web) {
        if (!ipLimiter.tryAcquire(regionService.clientIp(request))) {
            return tooMany();
        }
        Optional<ResolvedTopic> resolved = topicLinkService.resolve(token);
        if (resolved.isEmpty()) {
            return notFound();
        }
        ResolvedTopic link = resolved.get();
        if (!tokenLimiter.tryAcquire(token)) {
            return tooMany();
        }
        Optional<Visitor> visitor = visitorRepository.findById(link.visitorId());
        if (visitor.isEmpty()) {
            return notFound();
        }

        List<RenderItem> items = myFeedService.articles(visitor.get(), link.topic(), null, 0, maxItems).stream()
                .map(PublicTopicController::toItem).toList();
        String etag = FeedRenderer.etag(items);
        long lastModified = items.stream().map(RenderItem::publishedAt).filter(java.util.Objects::nonNull)
                .max(Instant::compareTo).orElseGet(Instant::now).toEpochMilli();

        if (web.checkNotModified(etag, lastModified)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).headers(common()).build();
        }

        String base = SiteUrls.baseUrl(request, configuredBaseUrl);
        String body = renderer.render(link.topic(), base + "/f/" + token + extension, base + "/", items);
        topicLinkService.recordAccess(link.topicLinkId());
        return ResponseEntity.ok().headers(common()).contentType(type).body(body);
    }

    private static RenderItem toItem(ArticleDto a) {
        return new RenderItem("article-" + a.id(), a.title(), a.link(), a.summary(), a.imageUrl(),
                a.sourceName(), a.sourceDomain(), a.publishedAt());
    }

    private HttpHeaders common() {
        HttpHeaders h = new HttpHeaders();
        h.set(HttpHeaders.CACHE_CONTROL, "public, max-age=" + cacheSeconds);
        h.set("X-Robots-Tag", "noindex, nofollow");
        h.set("X-Content-Type-Options", "nosniff");
        return h;
    }

    private ResponseEntity<String> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).headers(common())
                .contentType(MediaType.TEXT_PLAIN).body("Not found");
    }

    private ResponseEntity<String> tooMany() {
        HttpHeaders h = common();
        h.set(HttpHeaders.RETRY_AFTER, "60");
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).headers(h)
                .contentType(MediaType.TEXT_PLAIN).body("Too many requests");
    }
}
