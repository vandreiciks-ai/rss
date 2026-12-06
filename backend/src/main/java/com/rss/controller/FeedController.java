package com.rss.controller;

import com.rss.dto.CreateFeedRequest;
import com.rss.dto.FeedDto;
import com.rss.dto.FeedRulesDto;
import com.rss.entity.Feed;
import com.rss.service.AdminGuard;
import com.rss.service.FeedService;
import com.rss.service.RateLimiter;
import com.rss.service.RegionService;
import com.rss.service.TooManyRequestsException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Main feeds shown to everyone. Reading is public; every change requires admin (see {@link AdminGuard}). */
@RestController
@RequestMapping("/api/feeds")
public class FeedController {

    private final FeedService feedService;
    private final AdminGuard adminGuard;
    private final RegionService regionService;
    private final RateLimiter detectLimiter;

    public FeedController(FeedService feedService, AdminGuard adminGuard, RegionService regionService,
                          @Value("${rss.generate.resolves-per-hour-per-ip:30}") int detectsPerHourPerIp) {
        this.feedService = feedService;
        this.adminGuard = adminGuard;
        this.regionService = regionService;
        this.detectLimiter = new RateLimiter(detectsPerHourPerIp, Duration.ofHours(1));
    }

    @GetMapping
    public List<FeedDto> list() {
        return feedService.listFeeds().stream().map(FeedDto::from).toList();
    }

    /** Finds the feed URLs a website offers (same logic as /api/v1/feeds). Public: visitors use it too. */
    @GetMapping("/detect")
    public List<String> detect(@RequestParam String url, HttpServletRequest request) {
        if (url == null || url.isBlank() || url.length() > 500) {
            throw new IllegalArgumentException("url is required and must be at most 500 characters");
        }
        if (!adminGuard.isAdmin(request) && !detectLimiter.tryAcquire(regionService.clientIp(request))) {
            throw new TooManyRequestsException("Too many lookups from your network. Try again in an hour.");
        }
        return feedService.detectFeeds(url);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FeedDto create(@Valid @RequestBody CreateFeedRequest body, HttpServletRequest request) {
        adminGuard.requireAdmin(request);
        return dto(feedService.addFeed(body.url(), body.title(), body.topic()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        adminGuard.requireAdmin(request);
        feedService.deleteFeed(id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}")
    public FeedDto setEnabled(@PathVariable Long id, @RequestBody Map<String, Boolean> body,
                              HttpServletRequest request) {
        adminGuard.requireAdmin(request);
        Boolean enabled = body.get("enabled");
        if (enabled == null) {
            throw new IllegalArgumentException("'enabled' is required");
        }
        return dto(feedService.setEnabled(id, enabled));
    }

    @GetMapping("/{id}/rules")
    public FeedRulesDto getRules(@PathVariable Long id, HttpServletRequest request) {
        adminGuard.requireAdmin(request);
        return feedService.getRules(id);
    }

    @PutMapping("/{id}/rules")
    public FeedRulesDto updateRules(@PathVariable Long id, @RequestBody FeedRulesDto body,
                                    HttpServletRequest request) {
        adminGuard.requireAdmin(request);
        return feedService.updateRules(id, body);
    }

    /** Builds the DTO with the rules read inside a transaction. */
    private FeedDto dto(Feed feed) {
        return feedService.feedDto(feed.getId());
    }

    @PostMapping("/{id}/refresh")
    public FeedDto refreshOne(@PathVariable Long id, HttpServletRequest request) {
        adminGuard.requireAdmin(request);
        return dto(feedService.refreshFeedById(id));
    }

    @PostMapping("/refresh")
    public ResponseEntity<Void> refreshAll(HttpServletRequest request) {
        adminGuard.requireAdmin(request);
        feedService.refreshAll();
        return ResponseEntity.noContent().build();
    }
}
