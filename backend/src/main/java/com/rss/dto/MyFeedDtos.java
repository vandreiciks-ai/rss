package com.rss.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** Request/response shapes for a visitor's own feeds (/api/me). */
public final class MyFeedDtos {

    private MyFeedDtos() {
    }

    public record AddMyFeedRequest(
            @NotBlank @Size(max = 500) String url,
            @Size(max = 200) String title,
            @Size(max = 100) String topic) {
    }

    /** The visitor's chosen order of their feeds, as feed ids. */
    public record ReorderRequest(java.util.List<Long> feedIds) {
    }

    /** The visitor's plan and how much of it is used. */
    public record PlanDto(String plan, int maxFeeds, int usedFeeds) {
    }

    /** A feed the visitor follows, with the visitor's own name and topic. */
    public record MyFeedDto(
            Long feedId,
            String url,
            String title,
            String topic,
            Instant lastFetchedAt,
            String lastError) {
    }
}
