package com.rss.feed.generator;

import java.net.URI;
import java.util.Locale;

/** Sources that can no longer be added. Pure and deterministic: no I/O, no Spring. */
public final class BlockedSources {

    public static final String REDDIT_MESSAGE =
            "Reddit stopped offering RSS feeds in November 2026, so Reddit sources can't be added.";

    private BlockedSources() {}

    /** True if the URL's host is reddit.com, redd.it or any subdomain of them (case-insensitive). */
    public static boolean isReddit(String url) {
        if (url == null) {
            return false;
        }
        String value = url.trim();
        if (value.isEmpty()) {
            return false;
        }
        if (!value.contains("://")) {
            value = "https://" + value;
        }
        String host;
        try {
            host = new URI(value).getHost();
        } catch (Exception e) {
            return false;
        }
        if (host == null) {
            return false;
        }
        host = host.toLowerCase(Locale.ROOT);
        return host.equals("reddit.com") || host.endsWith(".reddit.com") || host.equals("redd.it");
    }

    /** Throws IllegalArgumentException (mapped to HTTP 400) if the URL is a Reddit URL. */
    public static void rejectReddit(String url) {
        if (isReddit(url)) {
            throw new IllegalArgumentException(REDDIT_MESSAGE);
        }
    }
}
