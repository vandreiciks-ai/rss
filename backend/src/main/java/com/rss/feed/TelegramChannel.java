package com.rss.feed;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Recognises public Telegram channel links and builds the public web preview URL (https://t.me/s/name). */
public final class TelegramChannel {

    public static final String PRIVATE_LINK_MESSAGE =
            "Private Telegram chats and invite links can't be followed. Use a public channel link like t.me/channelname";

    private static final Pattern NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{3,31}$");
    private static final Set<String> RESERVED = Set.of(
            "joinchat", "addstickers", "addemoji", "addtheme", "addlist", "setlanguage", "confirmphone",
            "share", "proxy", "socks", "login", "contact", "boost", "iv", "invoice", "giftcode");
    private static final Set<String> HOSTS = Set.of("t.me", "www.t.me", "telegram.me", "www.telegram.me");
    private static final Set<String> PREVIEW_HOSTS = Set.of("t.me", "www.t.me");

    private TelegramChannel() {
    }

    public static boolean isValidName(String name) {
        return name != null && NAME.matcher(name).matches() && !RESERVED.contains(name.toLowerCase(Locale.ROOT));
    }

    /** Lower-cased channel name for t.me/name, t.me/name/123 and t.me/s/name links. */
    public static Optional<String> channelFromUrl(URI uri) {
        if (!isTelegramHost(uri) || isPrivateLink(uri)) return Optional.empty();
        String[] parts = segments(uri);
        if (parts.length == 0) return Optional.empty();
        String candidate = parts[0];
        if (candidate.equals("s")) {
            if (parts.length < 2) return Optional.empty();
            candidate = parts[1];
        }
        return isValidName(candidate) ? Optional.of(candidate.toLowerCase(Locale.ROOT)) : Optional.empty();
    }

    public static String previewUrl(String name) {
        return "https://t.me/s/" + name.toLowerCase(Locale.ROOT);
    }

    /** True for exactly https://t.me/s/&lt;name&gt; (optional trailing slash, no query). */
    public static boolean isPreviewUrl(String url) {
        if (url == null) return false;
        URI uri;
        try {
            uri = new URI(url.trim());
        } catch (Exception e) {
            return false;
        }
        String host = uri.getHost();
        if (host == null || !PREVIEW_HOSTS.contains(host.toLowerCase(Locale.ROOT)) || uri.getRawQuery() != null) {
            return false;
        }
        String[] parts = segments(uri);
        return parts.length == 2 && parts[0].equals("s") && isValidName(parts[1]);
    }

    public static boolean isPrivateLink(URI uri) {
        if (!isTelegramHost(uri)) return false;
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        String lower = path.toLowerCase(Locale.ROOT);
        return path.startsWith("/+") || lower.startsWith("/joinchat") || lower.startsWith("/c/");
    }

    private static boolean isTelegramHost(URI uri) {
        return uri != null && uri.getHost() != null && HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT));
    }

    private static String[] segments(URI uri) {
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        if (path.startsWith("/")) path = path.substring(1);
        if (path.isEmpty()) return new String[0];
        return path.split("/");
    }
}
