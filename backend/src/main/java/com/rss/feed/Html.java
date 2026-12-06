package com.rss.feed;

import com.rss.feed.model.FeedModels.Image;
import org.springframework.web.util.HtmlUtils;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small HTML helpers (text extraction, first image, tag attributes) without an HTML parser dependency. */
final class Html {

    private static final Pattern SCRIPT_STYLE = Pattern.compile("(?is)<(script|style)\\b.*?</\\1\\s*>");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern BLOCK_TAG = Pattern.compile("(?i)<\\s*(br|/p|/div|/li|/h[1-6])\\b[^>]*>");
    private static final Pattern TAG = Pattern.compile("(?s)<[^>]*>");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00A0]+");
    private static final Pattern IMG = Pattern.compile("(?is)<img\\b[^>]*>");
    private static final Pattern ATTR = Pattern.compile("(?s)([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))");

    private Html() {
    }

    /** HTML or entity-encoded text to plain text; null when empty. */
    static String text(String html) {
        if (html == null || html.isBlank()) return null;
        String s = SCRIPT_STYLE.matcher(html).replaceAll(" ");
        s = COMMENT.matcher(s).replaceAll(" ");
        s = BLOCK_TAG.matcher(s).replaceAll(" ");
        s = TAG.matcher(s).replaceAll("");
        s = HtmlUtils.htmlUnescape(s);
        s = WHITESPACE.matcher(s).replaceAll(" ").trim();
        return s.isEmpty() ? null : s;
    }

    /** Attributes of a single tag such as {@code <link rel="alternate" href="...">}; names lower-cased. */
    static Map<String, String> attributes(String tag) {
        Map<String, String> attrs = new LinkedHashMap<>();
        Matcher m = ATTR.matcher(tag);
        while (m.find()) {
            String value = m.group(3) != null ? m.group(3) : m.group(4) != null ? m.group(4) : m.group(5);
            attrs.putIfAbsent(m.group(1).toLowerCase(Locale.ROOT), HtmlUtils.htmlUnescape(value).trim());
        }
        return attrs;
    }

    /** First {@code <img src>} as an absolute http(s) URL, with width/height when present. */
    static Image firstImage(String html, String baseUrl) {
        if (html == null) return null;
        Matcher m = IMG.matcher(html);
        while (m.find()) {
            Map<String, String> attrs = attributes(m.group());
            String src = resolve(baseUrl, attrs.get("src"));
            if (isHttp(src)) {
                return new Image(src, toInt(attrs.get("width")), toInt(attrs.get("height")));
            }
        }
        return null;
    }

    static String resolve(String base, String href) {
        if (href == null || href.isBlank()) return null;
        try {
            URI ref = URI.create(href.trim().replace(" ", "%20"));
            if (ref.isAbsolute() || base == null || base.isBlank()) return ref.toString();
            return URI.create(base).resolve(ref).toString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static boolean isHttp(String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private static Integer toInt(String value) {
        try {
            return value == null ? null : Integer.valueOf(value.replace("px", "").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
