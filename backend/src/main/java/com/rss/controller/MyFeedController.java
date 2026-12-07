package com.rss.controller;

import com.rss.dto.ArticleDto;
import com.rss.dto.MyFeedDtos.AddMyFeedRequest;
import com.rss.dto.MyFeedDtos.MyFeedDto;
import com.rss.dto.MyFeedDtos.PlanDto;
import com.rss.dto.MyFeedDtos.ReorderRequest;
import org.springframework.http.CacheControl;
import com.rss.dto.FeedRulesDto;
import com.rss.dto.SectionDto;
import com.rss.entity.Visitor;
import com.rss.feed.generator.BlockedSources;
import com.rss.service.MyFeedService;
import com.rss.service.RegionService;
import com.rss.service.VisitorService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.NoSuchElementException;

/**
 * The current visitor's own feeds, identified by the anonymous cookie (no login).
 * Read endpoints never create a visitor; adding the first feed does.
 */
@RestController
@RequestMapping("/api/me")
@Validated
public class MyFeedController {

    private final VisitorService visitorService;
    private final MyFeedService myFeedService;
    private final RegionService regionService;

    public MyFeedController(VisitorService visitorService, MyFeedService myFeedService, RegionService regionService) {
        this.visitorService = visitorService;
        this.myFeedService = myFeedService;
        this.regionService = regionService;
    }

    @GetMapping("/feeds")
    public List<MyFeedDto> feeds(HttpServletRequest request) {
        return visitorService.current(request).map(myFeedService::list).orElse(List.of());
    }

    @GetMapping("/plan")
    public ResponseEntity<PlanDto> plan(HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(myFeedService.plan(visitorService.current(request)));
    }

    @PostMapping("/feeds")
    @ResponseStatus(HttpStatus.CREATED)
    public MyFeedDto add(@Valid @RequestBody AddMyFeedRequest body,
                         HttpServletRequest request, HttpServletResponse response) {
        BlockedSources.rejectReddit(body.url());
        myFeedService.checkAddAllowed(regionService.clientIp(request));
        return myFeedService.add(visitorService.currentOrCreate(request, response),
                body.url(), body.title(), body.topic());
    }

    @PutMapping("/feeds/order")
    public List<MyFeedDto> reorder(@RequestBody ReorderRequest body, HttpServletRequest request) {
        return visitorService.current(request)
                .map(v -> myFeedService.reorder(v, body == null ? null : body.feedIds()))
                .orElse(List.of());
    }

    @DeleteMapping("/feeds/{feedId}")
    public ResponseEntity<Void> remove(@PathVariable Long feedId, HttpServletRequest request) {
        visitorService.current(request).ifPresent(v -> myFeedService.remove(v, feedId));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/feeds/{feedId}/rules")
    public FeedRulesDto getRules(@PathVariable Long feedId, HttpServletRequest request) {
        Visitor visitor = visitorService.current(request)
                .orElseThrow(() -> new NoSuchElementException("You don't follow this feed"));
        return myFeedService.getRules(visitor, feedId);
    }

    @PutMapping("/feeds/{feedId}/rules")
    public FeedRulesDto updateRules(@PathVariable Long feedId, @RequestBody FeedRulesDto body,
                                    HttpServletRequest request) {
        Visitor visitor = visitorService.current(request)
                .orElseThrow(() -> new NoSuchElementException("You don't follow this feed"));
        return myFeedService.updateRules(visitor, feedId, body);
    }

    @GetMapping("/sections")
    public List<SectionDto> sections(@RequestParam(defaultValue = "8") @Min(1) @Max(50) int limit,
                                     HttpServletRequest request) {
        return visitorService.current(request).map(v -> myFeedService.sections(v, limit)).orElse(List.of());
    }

    /** Newest first. Optional {@code topic} (one of the visitor's topics) or {@code feedId}. */
    @GetMapping("/articles")
    public List<ArticleDto> articles(@RequestParam(required = false) String topic,
                                     @RequestParam(required = false) Long feedId,
                                     @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page,
                                     @RequestParam(defaultValue = "24") @Min(1) @Max(100) int limit,
                                     HttpServletRequest request) {
        return visitorService.current(request)
                .map(v -> myFeedService.articles(v, topic, feedId, page, limit))
                .orElse(List.of());
    }
}
