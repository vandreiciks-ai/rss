package com.rss.feed.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;
import java.util.Map;

/**
 * JSON shapes of the public feed API. Field names follow https://docs.rssapi.net/
 * (snake_case, nulls included).
 */
public final class FeedModels {

    private FeedModels() {
    }

    public record Author(String name, String url, String avatar, String email) {
    }

    public record Details(String language, List<String> categories, List<Author> authors, String copyright) {
        public static Details empty() {
            return new Details(null, List.of(), List.of(), null);
        }
    }

    @JsonPropertyOrder({"title", "description", "homepage", "feed_url", "additional_details"})
    public record FeedInfo(
            String title,
            String description,
            String homepage,
            @JsonProperty("feed_url") String feedUrl,
            @JsonProperty("additional_details") Details additionalDetails) {
    }

    public record Content(String text, String html) {
    }

    public record Image(String url, Integer width, Integer height) {
        public static final Image NONE = new Image(null, null, null);
    }

    @JsonPropertyOrder({"title", "link", "description", "content", "guid", "image", "additional_details", "time", "timestamp"})
    public record FeedEntry(
            String title,
            String link,
            String description,
            Content content,
            String guid,
            Image image,
            @JsonProperty("additional_details") Details additionalDetails,
            String time,
            Long timestamp) {
    }

    /** Internal result of parsing one feed. {@code type} is rss, atom or json. */
    public record ParsedFeed(String type, FeedInfo info, List<FeedEntry> entries) {
    }

    // ---- endpoint results ----

    public record GetResult(Map<String, Object> settings, FeedInfo info, List<FeedEntry> entries) {
    }

    public record CombineResult(Map<String, Object> settings, List<FeedInfo> info, List<FeedEntry> entries) {
    }

    public record ValidateResult(
            @JsonProperty("valid_feed") boolean validFeed,
            @JsonProperty("feed_type") String feedType) {
    }

    public record DetectedFeed(String type, String title, String url) {
    }

    public record DetectResult(
            String title,
            List<String> feeds,
            @JsonProperty("all_feeds") List<DetectedFeed> allFeeds) {
    }
}
