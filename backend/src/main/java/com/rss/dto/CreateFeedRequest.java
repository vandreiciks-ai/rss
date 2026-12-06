package com.rss.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateFeedRequest(
        @NotBlank @Size(max = 500) String url,
        @Size(max = 200) String title,
        @NotBlank @Size(max = 100) String topic) {
}
