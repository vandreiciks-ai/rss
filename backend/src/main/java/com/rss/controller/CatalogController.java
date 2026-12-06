package com.rss.controller;

import com.rss.service.Catalog;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

/** Read-only, cacheable catalog of curated sources. */
@RestController
public class CatalogController {

    public record CatalogResponse(List<String> categories, List<Catalog.Entry> entries) {}

    @GetMapping("/api/catalog")
    public ResponseEntity<CatalogResponse> catalog() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(new CatalogResponse(Catalog.CATEGORIES, Catalog.ENTRIES));
    }
}
