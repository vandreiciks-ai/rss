package com.rss.controller;

import com.rss.feed.FeedApiService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Public feed API modelled on https://docs.rssapi.net/ (no API key, served by this backend).
 * Every endpoint accepts GET query parameters or POST form parameters and returns
 * {@code {"ok": true, "result": ...}}; errors return {@code {"ok": false, "error": "..."}}.
 */
@RestController
@ConditionalOnProperty(name = "rss.public-api.enabled", havingValue = "true")
@RequestMapping("/api/v1")
public class FeedApiController {

    private final FeedApiService service;

    public FeedApiController(FeedApiService service) {
        this.service = service;
    }

    /** Parse one RSS, ATOM or JSON feed. */
    @RequestMapping(value = "/get", method = {RequestMethod.GET, RequestMethod.POST})
    public Map<String, Object> get(@RequestParam String url,
                                   @RequestParam(required = false) Integer limit,
                                   @RequestParam(required = false) String search,
                                   @RequestParam(required = false) String sort) {
        return ok(service.get(url, limit, search, sort));
    }

    /** Check whether a URL hosts a valid feed. */
    @RequestMapping(value = "/validate", method = {RequestMethod.GET, RequestMethod.POST})
    public Map<String, Object> validate(@RequestParam String url) {
        return ok(service.validate(url));
    }

    /** Find the feeds a website offers. */
    @RequestMapping(value = "/feeds", method = {RequestMethod.GET, RequestMethod.POST})
    public Map<String, Object> feeds(@RequestParam String url) {
        return ok(service.detect(url));
    }

    /** Merge several feeds into one chronological list. Accepts url[]=A&url[]=B (or url=A&url=B). */
    @RequestMapping(value = "/combine", method = {RequestMethod.GET, RequestMethod.POST})
    public Map<String, Object> combine(@RequestParam(name = "url[]", required = false) List<String> urlArray,
                                       @RequestParam(name = "url", required = false) List<String> urlList,
                                       @RequestParam(required = false) Integer limit,
                                       @RequestParam(required = false) String search,
                                       @RequestParam(required = false) String sort) {
        List<String> urls = new ArrayList<>();
        if (urlArray != null) urls.addAll(urlArray);
        if (urlList != null) urls.addAll(urlList);
        return ok(service.combine(urls, limit, search, sort));
    }

    private static Map<String, Object> ok(Object result) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("result", result);
        return body;
    }
}
