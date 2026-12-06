package com.rss.dto;

import java.util.List;

/** regional = a country section for the visitor's region (as opposed to an international one). */
public record SectionDto(String topic, List<ArticleDto> articles, boolean regional) {

    public SectionDto(String topic, List<ArticleDto> articles) {
        this(topic, articles, false);
    }
}
