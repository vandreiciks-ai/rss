package com.rss.controller;

import com.rss.dto.ArticleDto;
import com.rss.dto.SectionDto;
import com.rss.service.ArticleService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.util.List;

@RestController
@RequestMapping("/api")
@Validated
public class ArticleController {

    private final ArticleService articleService;

    public ArticleController(ArticleService articleService) {
        this.articleService = articleService;
    }

    /** Home page data: one section per topic. */
    @GetMapping("/sections")
    public List<SectionDto> sections(@RequestParam(defaultValue = "6") @Min(1) @Max(50) int limit) {
        return articleService.allSections(limit);
    }

    @GetMapping("/topics")
    public List<String> topics() {
        return articleService.topics();
    }

    /**
     * Newest first, {@code page} starts at 0. Pass exactly one of {@code topic} (topic page: all sources)
     * or {@code source} (source page: all topics).
     */
    @GetMapping("/articles")
    public List<ArticleDto> articles(@RequestParam(required = false) String topic,
                                     @RequestParam(required = false) String source,
                                     @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page,
                                     @RequestParam(defaultValue = "24") @Min(1) @Max(100) int limit) {
        boolean hasTopic = topic != null && !topic.isBlank();
        boolean hasSource = source != null && !source.isBlank();
        if (hasTopic == hasSource) {
            throw new IllegalArgumentException("Pass either 'topic' or 'source'");
        }
        return hasTopic ? articleService.articles(topic, page, limit)
                : articleService.articlesFromSource(source, page, limit);
    }
}
