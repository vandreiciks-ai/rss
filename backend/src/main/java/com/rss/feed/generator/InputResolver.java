package com.rss.feed.generator;

import com.rss.feed.TelegramChannel;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Classifies free-form user input (URL, handle, subreddit, keyword) and, where possible,
 * builds the feed URL directly. Pure and deterministic: no I/O, no Spring.
 *
 * <p>Reddit input is still classified (SUBREDDIT, REDDIT_USER), but the controllers reject
 * Reddit sources because Reddit no longer publishes RSS feeds.
 *
 * <p>Free text that is not a URL or domain is classified as KEYWORD_SEARCH. The classification is kept,
 * but GenerateController rejects KEYWORD_SEARCH before any fetch (keyword search is not available).
 */
public final class InputResolver {

    public enum InputKind {
        DIRECT_FEED, WEBSITE, YOUTUBE_CHANNEL, YOUTUBE_PLAYLIST, YOUTUBE_HANDLE,
        SUBREDDIT, REDDIT_USER, KEYWORD_SEARCH, TELEGRAM_CHANNEL
    }

    public record SearchRegion(String country, String lang) {}

    /** feedUrl is set for built kinds; detectUrl is set for WEBSITE and YOUTUBE_HANDLE. */
    public record Resolution(InputKind kind, String feedUrl, String detectUrl) {}

    private static final int MAX_LENGTH = 500;

    private static final Pattern SUBREDDIT_TEXT = Pattern.compile("^/?r/([A-Za-z0-9_]{2,21})/?$");
    private static final Pattern USER_TEXT = Pattern.compile("^/?u/([A-Za-z0-9_-]{3,20})/?$");
    private static final Pattern SUBREDDIT_NAME = Pattern.compile("^[A-Za-z0-9_]{2,21}$");
    private static final Pattern USER_NAME = Pattern.compile("^[A-Za-z0-9_-]{3,20}$");
    private static final Pattern CHANNEL_ID = Pattern.compile("^UC[A-Za-z0-9_-]+$");
    private static final Pattern PLAYLIST_ID = Pattern.compile("^[A-Za-z0-9_-]+$");
    private static final Pattern EXPLICIT_SCHEME = Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*)://.*$", Pattern.DOTALL);
    private static final Pattern OPAQUE_SCHEME =
            Pattern.compile("^(javascript|mailto|data|file|tel|ftp|vbscript|about|blob):.*$",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern DOMAIN_HOST =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9.-]*\\.[A-Za-z0-9-]+(:\\d{1,5})?$");

    private static final java.util.Set<String> YOUTUBE_HOSTS =
            java.util.Set.of("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com");
    private static final java.util.Set<String> REDDIT_HOSTS =
            java.util.Set.of("reddit.com", "www.reddit.com", "old.reddit.com", "new.reddit.com");

    private InputResolver() {}

    public static Resolution classify(String input, SearchRegion region) {
        String value = input == null ? "" : input.trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Enter a website, feed URL, YouTube channel or Telegram channel");
        }
        if (value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Input is too long (max 500 characters)");
        }

        Matcher m = SUBREDDIT_TEXT.matcher(value);
        if (m.matches()) {
            return new Resolution(InputKind.SUBREDDIT, subredditFeed(m.group(1)), null);
        }
        m = USER_TEXT.matcher(value);
        if (m.matches()) {
            return new Resolution(InputKind.REDDIT_USER, userFeed(m.group(1)), null);
        }

        Matcher sm = EXPLICIT_SCHEME.matcher(value);
        if (sm.matches()) {
            String scheme = sm.group(1).toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                throw new IllegalArgumentException("Only http and https links are supported");
            }
            return classifyUrl(value);
        }
        if (OPAQUE_SCHEME.matcher(value).matches()) {
            throw new IllegalArgumentException("Only http and https links are supported");
        }
        if (looksLikeDomain(value)) {
            return classifyUrl("https://" + value);
        }
        return keywordSearch(value, region);
    }

    private static boolean looksLikeDomain(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return false;
            }
        }
        int end = value.length();
        for (char c : new char[] {'/', '?', '#'}) {
            int idx = value.indexOf(c);
            if (idx >= 0 && idx < end) {
                end = idx;
            }
        }
        String host = value.substring(0, end);
        return DOMAIN_HOST.matcher(host).matches();
    }

    private static Resolution classifyUrl(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (Exception e) {
            return website(url);
        }
        String host = uri.getHost();
        if (host == null) {
            return website(url);
        }
        if (TelegramChannel.isPrivateLink(uri)) {
            throw new IllegalArgumentException(TelegramChannel.PRIVATE_LINK_MESSAGE);
        }
        Optional<String> telegram = TelegramChannel.channelFromUrl(uri);
        if (telegram.isPresent()) {
            return new Resolution(InputKind.TELEGRAM_CHANNEL, TelegramChannel.previewUrl(telegram.get()), null);
        }
        host = host.toLowerCase(Locale.ROOT);
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        String query = uri.getRawQuery();

        if (YOUTUBE_HOSTS.contains(host)) {
            return classifyYoutube(url, host, uri, path, query);
        }
        if (REDDIT_HOSTS.contains(host)) {
            return classifyReddit(url, path);
        }
        return website(url);
    }

    private static Resolution classifyYoutube(String url, String host, URI uri, String path, String query) {
        if (path.startsWith("/channel/")) {
            String id = firstSegment(path.substring("/channel/".length()));
            if (CHANNEL_ID.matcher(id).matches()) {
                return new Resolution(InputKind.YOUTUBE_CHANNEL,
                        "https://www.youtube.com/feeds/videos.xml?channel_id=" + enc(id), null);
            }
            return website(url);
        }
        String list = queryParam(query, "list");
        if (list != null && PLAYLIST_ID.matcher(list).matches() && !path.startsWith("/feeds/")) {
            return new Resolution(InputKind.YOUTUBE_PLAYLIST,
                    "https://www.youtube.com/feeds/videos.xml?playlist_id=" + enc(list), null);
        }
        if (path.startsWith("/@") || path.startsWith("/c/") || path.startsWith("/user/")) {
            StringBuilder sb = new StringBuilder("https://").append(host);
            if (uri.getRawAuthority() != null) {
                sb.setLength(0);
                sb.append("https://").append(uri.getRawAuthority().toLowerCase(Locale.ROOT));
            }
            sb.append(path);
            if (query != null) {
                sb.append('?').append(query);
            }
            return new Resolution(InputKind.YOUTUBE_HANDLE, null, sb.toString());
        }
        return website(url);
    }

    private static Resolution classifyReddit(String url, String path) {
        String[] parts = path.split("/");
        // parts[0] is empty for a leading slash
        if (parts.length >= 3 && parts[0].isEmpty()) {
            String kind = parts[1].toLowerCase(Locale.ROOT);
            String name = parts[2];
            if (kind.equals("r") && SUBREDDIT_NAME.matcher(name).matches()) {
                return new Resolution(InputKind.SUBREDDIT, subredditFeed(name), null);
            }
            if ((kind.equals("user") || kind.equals("u")) && USER_NAME.matcher(name).matches()) {
                return new Resolution(InputKind.REDDIT_USER, userFeed(name), null);
            }
        }
        return website(url);
    }

    private static Resolution keywordSearch(String keyword, SearchRegion region) {
        String country = "US";
        String lang = "en";
        if (region != null) {
            if (region.country() != null && !region.country().isBlank()) {
                country = region.country().trim();
            }
            if (region.lang() != null && !region.lang().isBlank()) {
                lang = region.lang().trim();
            }
        }
        if (region == null || region.country() == null || region.country().isBlank()
                || region.lang() == null || region.lang().isBlank()) {
            country = "US";
            lang = "en";
        }
        String cc = country.toUpperCase(Locale.ROOT);
        String ll = lang.toLowerCase(Locale.ROOT);
        String feed = "https://news.google.com/rss/search?q=" + enc(keyword)
                + "&hl=" + enc(ll)
                + "&gl=" + enc(cc)
                + "&ceid=" + enc(cc) + ":" + enc(ll);
        return new Resolution(InputKind.KEYWORD_SEARCH, feed, null);
    }

    private static Resolution website(String url) {
        return new Resolution(InputKind.WEBSITE, null, url);
    }

    private static String subredditFeed(String name) {
        return "https://www.reddit.com/r/" + enc(name) + "/.rss";
    }

    private static String userFeed(String name) {
        return "https://www.reddit.com/user/" + enc(name) + "/.rss";
    }

    private static String firstSegment(String s) {
        int i = s.indexOf('/');
        return i < 0 ? s : s.substring(0, i);
    }

    private static String queryParam(String rawQuery, String name) {
        if (rawQuery == null) {
            return null;
        }
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            String k = eq < 0 ? pair : pair.substring(0, eq);
            if (k.equals(name) && eq >= 0) {
                try {
                    return java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
