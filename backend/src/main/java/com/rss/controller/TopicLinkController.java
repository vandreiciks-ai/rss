package com.rss.controller;

import com.rss.dto.TopicLinkDto;
import com.rss.entity.Visitor;
import com.rss.service.TopicLinkService;
import com.rss.service.VisitorService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.NoSuchElementException;

/** Owner-facing access to the public feed links of the current visitor's topics. */
@RestController
@RequestMapping("/api/me/topics/{topic}/links")
public class TopicLinkController {

    private final VisitorService visitorService;
    private final TopicLinkService topicLinkService;
    private final String configuredBaseUrl;

    public TopicLinkController(VisitorService visitorService, TopicLinkService topicLinkService,
                               @Value("${rss.site.base-url:}") String configuredBaseUrl) {
        this.visitorService = visitorService;
        this.topicLinkService = topicLinkService;
        this.configuredBaseUrl = configuredBaseUrl;
    }

    @GetMapping
    public ResponseEntity<TopicLinkDto> get(@PathVariable String topic, HttpServletRequest request) {
        Visitor visitor = owner(request);
        return noStore(topicLinkService.getOrCreate(visitor, topic, SiteUrls.baseUrl(request, configuredBaseUrl)));
    }

    @PostMapping("/regenerate")
    public ResponseEntity<TopicLinkDto> regenerate(@PathVariable String topic, HttpServletRequest request) {
        Visitor visitor = owner(request);
        return noStore(topicLinkService.regenerate(visitor, topic, SiteUrls.baseUrl(request, configuredBaseUrl)));
    }

    private Visitor owner(HttpServletRequest request) {
        return visitorService.current(request)
                .orElseThrow(() -> new NoSuchElementException("You don't have this topic"));
    }

    private static ResponseEntity<TopicLinkDto> noStore(TopicLinkDto dto) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(dto);
    }
}
