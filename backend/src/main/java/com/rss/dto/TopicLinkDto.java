package com.rss.dto;

/** Public feed URLs for one of a visitor's topics. */
public record TopicLinkDto(String topic, String rssUrl, String atomUrl, String jsonUrl) {
}
