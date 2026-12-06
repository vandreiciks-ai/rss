package com.rss.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * sitemap.xml and robots.txt for search engines.
 * Lists the landing page and the FAQ page only: the site is user-driven, so there are no public topic or source pages.
 * Visitors' private pages (/my) are not listed.
 */
@RestController
public class SitemapController {

    private static final DateTimeFormatter W3C = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneOffset.UTC);
    private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofHours(1)).cachePublic();

    private final String configuredBaseUrl;

    public SitemapController(@Value("${rss.site.base-url:}") String configuredBaseUrl) {
        this.configuredBaseUrl = configuredBaseUrl == null ? "" : configuredBaseUrl.trim().replaceAll("/+$", "");
    }

    @GetMapping(value = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> sitemap(HttpServletRequest request) {
        String base = baseUrl(request);
        StringBuilder xml = new StringBuilder(64 * 1024)
                .append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");

        // Landing page
        url(xml, base + "/", null, "weekly", "1.0");
        // FAQ page
        url(xml, base + "/faq", null, "monthly", "0.6");

        xml.append("</urlset>\n");
        return ResponseEntity.ok().cacheControl(CACHE).body(xml.toString());
    }

    /**
     * Search engines only read robots.txt at the domain root (/robots.txt). This one is served at
     * {context}/robots.txt; it becomes effective if the app is deployed as the ROOT application
     * or copied to the server's root.
     */
    @GetMapping(value = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> robots(HttpServletRequest request) {
        String context = request.getContextPath() == null ? "" : request.getContextPath();
        // Pages are rendered in the browser from /api/home, /api/articles and /api/sections, so those
        // must stay crawlable or search engines see empty pages. Only private and costly endpoints are blocked.
        String body = "User-agent: *\n"
                + "Disallow: " + context + "/my\n"
                + "Disallow: " + context + "/f/\n"
                + "Disallow: " + context + "/api/me/\n"
                + "Disallow: " + context + "/api/v1/\n"
                + "Disallow: " + context + "/api/feeds\n"
                + "Disallow: " + context + "/api/admin/\n"
                + "Disallow: " + context + "/api/generate/\n"
                + "\n"
                + "Sitemap: " + baseUrl(request) + "/sitemap.xml\n";
        return ResponseEntity.ok().cacheControl(CACHE).body(body);
    }

    private String baseUrl(HttpServletRequest request) {
        return SiteUrls.baseUrl(request, configuredBaseUrl);
    }

    private static void url(StringBuilder xml, String loc, Instant lastmod, String changefreq, String priority) {
        xml.append("  <url><loc>").append(escape(loc)).append("</loc>");
        if (lastmod != null) xml.append("<lastmod>").append(W3C.format(lastmod)).append("</lastmod>");
        xml.append("<changefreq>").append(changefreq).append("</changefreq>")
                .append("<priority>").append(priority).append("</priority></url>\n");
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
