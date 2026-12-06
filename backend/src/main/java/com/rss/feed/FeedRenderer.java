package com.rss.feed;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Pure rendering of a {@link RenderItem} list to RSS 2.0, Atom 1.0 and JSON Feed 1.1. */
public final class FeedRenderer {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private FeedRenderer() {
    }

    public static String rss(String title, String selfUrl, String siteUrl, List<RenderItem> items) {
        List<RenderItem> list = items == null ? List.of() : items;
        StringBuilder sb = new StringBuilder(1024);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<rss version=\"2.0\" xmlns:atom=\"http://www.w3.org/2005/Atom\"")
                .append(" xmlns:media=\"http://search.yahoo.com/mrss/\">\n");
        sb.append("<channel>\n");
        sb.append("<title>").append(x(title)).append("</title>\n");
        sb.append("<link>").append(x(siteUrl)).append("</link>\n");
        sb.append("<description>").append(x(title)).append("</description>\n");
        sb.append("<lastBuildDate>").append(rfc1123(latest(list))).append("</lastBuildDate>\n");
        sb.append("<atom:link href=\"").append(x(selfUrl))
                .append("\" rel=\"self\" type=\"application/rss+xml\"/>\n");
        for (RenderItem it : list) {
            if (it == null) {
                continue;
            }
            sb.append("<item>\n");
            sb.append("<title>").append(x(it.title())).append("</title>\n");
            sb.append("<link>").append(x(it.link())).append("</link>\n");
            sb.append("<guid isPermaLink=\"false\">").append(x(it.uid())).append("</guid>\n");
            if (it.publishedAt() != null) {
                sb.append("<pubDate>").append(rfc1123(it.publishedAt())).append("</pubDate>\n");
            }
            sb.append("<description>").append(x(it.summary())).append("</description>\n");
            if (it.sourceName() != null && !it.sourceName().isBlank()) {
                sb.append("<source url=\"").append(x(siteUrl)).append("\">")
                        .append(x(it.sourceName())).append("</source>\n");
            }
            if (hasImage(it)) {
                String type = imageType(it.imageUrl());
                sb.append("<enclosure url=\"").append(x(it.imageUrl()))
                        .append("\" length=\"0\" type=\"").append(type).append("\"/>\n");
                sb.append("<media:content url=\"").append(x(it.imageUrl()))
                        .append("\" medium=\"image\" type=\"").append(type).append("\"/>\n");
            }
            sb.append("</item>\n");
        }
        sb.append("</channel>\n</rss>\n");
        return sb.toString();
    }

    public static String atom(String title, String selfUrl, String siteUrl, List<RenderItem> items) {
        List<RenderItem> list = items == null ? List.of() : items;
        StringBuilder sb = new StringBuilder(1024);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<feed xmlns=\"http://www.w3.org/2005/Atom\">\n");
        sb.append("<id>").append(x(selfUrl)).append("</id>\n");
        sb.append("<title>").append(x(title)).append("</title>\n");
        sb.append("<updated>").append(rfc3339(latest(list))).append("</updated>\n");
        sb.append("<link rel=\"self\" href=\"").append(x(selfUrl)).append("\"/>\n");
        sb.append("<link rel=\"alternate\" href=\"").append(x(siteUrl)).append("\"/>\n");
        for (RenderItem it : list) {
            if (it == null) {
                continue;
            }
            Instant when = it.publishedAt() != null ? it.publishedAt() : latest(list);
            sb.append("<entry>\n");
            sb.append("<id>urn:uuid:").append(entryUuid(it.uid())).append("</id>\n");
            sb.append("<title>").append(x(it.title())).append("</title>\n");
            sb.append("<link href=\"").append(x(it.link())).append("\"/>\n");
            sb.append("<published>").append(rfc3339(when)).append("</published>\n");
            sb.append("<updated>").append(rfc3339(when)).append("</updated>\n");
            sb.append("<summary>").append(x(it.summary())).append("</summary>\n");
            if (it.sourceName() != null && !it.sourceName().isBlank()) {
                sb.append("<source><title>").append(x(it.sourceName())).append("</title></source>\n");
            }
            if (hasImage(it)) {
                sb.append("<link rel=\"enclosure\" href=\"").append(x(it.imageUrl()))
                        .append("\" type=\"").append(imageType(it.imageUrl())).append("\"/>\n");
            }
            sb.append("</entry>\n");
        }
        sb.append("</feed>\n");
        return sb.toString();
    }

    public static String json(String title, String selfUrl, String siteUrl, List<RenderItem> items) {
        List<RenderItem> list = items == null ? List.of() : items;
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", "https://jsonfeed.org/version/1.1");
        root.put("title", title == null ? "" : title);
        root.put("home_page_url", siteUrl);
        root.put("feed_url", selfUrl);
        List<Map<String, Object>> out = new ArrayList<>();
        for (RenderItem it : list) {
            if (it == null) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", it.uid());
            m.put("url", it.link());
            m.put("title", it.title());
            m.put("content_text", it.summary() == null ? "" : it.summary());
            if (it.publishedAt() != null) {
                m.put("date_published", rfc3339(it.publishedAt()));
            }
            if (hasImage(it)) {
                m.put("image", it.imageUrl());
            }
            Map<String, Object> author = new HashMap<>();
            author.put("name", it.sourceName());
            m.put("authors", List.of(author));
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("name", it.sourceName());
            source.put("domain", it.sourceDomain());
            m.put("_source", source);
            out.add(m);
        }
        root.put("items", out);
        try {
            return MAPPER.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Quoted lowercase hex SHA-256 of {@code uid|title|link|publishedAt} lines joined by newline. */
    public static String etag(List<RenderItem> items) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        if (items != null) {
            for (RenderItem it : items) {
                if (it == null) {
                    continue;
                }
                if (!first) {
                    sb.append('\n');
                }
                first = false;
                sb.append(it.uid()).append('|').append(it.title()).append('|')
                        .append(it.link()).append('|').append(it.publishedAt());
            }
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2 + 2).append('"');
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.append('"').toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String x(String s) {
        return XmlText.escape(s);
    }

    private static boolean hasImage(RenderItem it) {
        return it.imageUrl() != null && !it.imageUrl().isBlank();
    }

    private static String imageType(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        int cut = u.indexOf('?');
        if (cut >= 0) {
            u = u.substring(0, cut);
        }
        int hash = u.indexOf('#');
        if (hash >= 0) {
            u = u.substring(0, hash);
        }
        if (u.endsWith(".png")) {
            return "image/png";
        }
        if (u.endsWith(".gif")) {
            return "image/gif";
        }
        if (u.endsWith(".webp")) {
            return "image/webp";
        }
        return "image/jpeg";
    }

    private static Instant latest(List<RenderItem> items) {
        Instant best = null;
        for (RenderItem it : items) {
            if (it != null && it.publishedAt() != null && (best == null || it.publishedAt().isAfter(best))) {
                best = it.publishedAt();
            }
        }
        return best != null ? best : Instant.now();
    }

    private static String rfc1123(Instant t) {
        return DateTimeFormatter.RFC_1123_DATE_TIME.format(t.atOffset(ZoneOffset.UTC));
    }

    private static String rfc3339(Instant t) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(t.atOffset(ZoneOffset.UTC).withNano(0));
    }

    private static UUID entryUuid(String uid) {
        return UUID.nameUUIDFromBytes((uid == null ? "" : uid).getBytes(StandardCharsets.UTF_8));
    }
}
