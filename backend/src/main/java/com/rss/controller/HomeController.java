package com.rss.controller;

import com.rss.dto.HomeDto;
import com.rss.service.ArticleService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Home page: every topic, visitors follow or hide what they want in the browser. */
@RestController
@RequestMapping("/api")
@Validated
public class HomeController {

    private final ArticleService articleService;

    public HomeController(ArticleService articleService) {
        this.articleService = articleService;
    }

    /**
     * @param region ignored; still accepted so old links with ?region=... keep working
     */
    @GetMapping("/home")
    public HomeDto home(@RequestParam(defaultValue = "8") @Min(1) @Max(50) int limit,
                        @RequestParam(required = false) String region) {
        return new HomeDto(articleService.allSections(limit));
    }
}
