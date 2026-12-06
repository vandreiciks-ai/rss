package com.rss.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** Request/response shapes for the feed generator (/api/generate). */
public final class GenerateDtos {

    private GenerateDtos() {
    }

    public record ResolveRequest(
            @NotBlank @Size(max = 500) String input,
            @Size(max = 2) String country,
            @Size(max = 5) String lang) {
    }

    /** One candidate feed when several were detected. */
    public record FeedChoice(String feedUrl, String title, String type) {
    }

    /** Outcome of resolving an input: status is "resolved", "choose" or "not_found". */
    public record ResolveResponse(
            String status,
            String feedUrl,
            String title,
            String kind,
            List<FeedChoice> choices) {

        public static ResolveResponse resolved(String feedUrl, String title, String kind) {
            return new ResolveResponse("resolved", feedUrl, title, kind, null);
        }

        public static ResolveResponse choose(List<FeedChoice> choices) {
            return new ResolveResponse("choose", null, null, null, choices);
        }

        public static ResolveResponse notFound() {
            return new ResolveResponse("not_found", null, null, null, null);
        }
    }

    public record CreateGeneratedFeedRequest(
            @NotBlank @Size(max = 500) String feedUrl,
            @Size(max = 100) String topic) {
    }

    public record PreviewItem(
            String title,
            String link,
            String summary,
            String imageUrl,
            Instant publishedAt) {
    }

    public record PreviewResponse(String title, String siteUrl, List<PreviewItem> items) {
    }
}
