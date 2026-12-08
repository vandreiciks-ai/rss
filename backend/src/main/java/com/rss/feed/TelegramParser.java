package com.rss.feed;

import com.rss.feed.model.FeedModels.Content;
import com.rss.feed.model.FeedModels.Details;
import com.rss.feed.model.FeedModels.FeedEntry;
import com.rss.feed.model.FeedModels.FeedInfo;
import com.rss.feed.model.FeedModels.Image;
import com.rss.feed.model.FeedModels.ParsedFeed;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Converts the public web preview page of a Telegram channel (https://t.me/s/name) into a ParsedFeed. */
@Component
public class TelegramParser {

    private static final int MAX_TITLE = 120;
    private static final int MAX_DESCRIPTION = 500;
    private static final Pattern BG_IMAGE =
            Pattern.compile("background-image:\\s*url\\(['\"]?(.*?)['\"]?\\)", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).withZone(ZoneOffset.UTC);
    private static final String VIDEO_SELECTOR =
            ".tgme_widget_message_video_thumb, .tgme_widget_message_video_player, .tgme_widget_message_roundvideo_player";

    public ParsedFeed parse(byte[] body, String previewUrl) {
        if (body == null || body.length == 0) {
            throw new FeedException("Invalid Feed: empty response");
        }
        Document doc = Jsoup.parse(new String(body, StandardCharsets.UTF_8), previewUrl);

        List<FeedEntry> entries = new ArrayList<>();
        for (Element message : doc.select("div.tgme_widget_message[data-post]")) {
            if (message.hasClass("service_message")) continue;
            String post = message.attr("data-post").trim();
            if (post.isEmpty()) continue;
            entries.add(entry(message, "https://t.me/" + post));
        }

        boolean hasChannelInfo = !doc.select(".tgme_channel_info").isEmpty();
        if (entries.isEmpty() && !hasChannelInfo) {
            throw new FeedException("This Telegram channel is private, doesn't exist, or has web preview turned off");
        }
        Collections.reverse(entries); // the page lists oldest first

        return new ParsedFeed("rss", info(doc, previewUrl), entries);
    }

    private static FeedInfo info(Document doc, String previewUrl) {
        String trimmed = previewUrl.endsWith("/") ? previewUrl.substring(0, previewUrl.length() - 1) : previewUrl;
        String name = trimmed.substring(trimmed.lastIndexOf('/') + 1);
        String title = blank(doc.select("meta[property=og:title]").attr("content"));
        if (title == null) {
            Element header = doc.selectFirst(".tgme_channel_info_header_title");
            title = header == null ? null : blank(header.text());
        }
        if (title == null) title = "@" + name;
        String description = blank(doc.select("meta[property=og:description]").attr("content"));
        return new FeedInfo(title, description, "https://t.me/" + name, previewUrl, Details.empty());
    }

    private static FeedEntry entry(Element message, String link) {
        Element textEl = null;
        for (Element e : message.select(".tgme_widget_message_text")) {
            if (e.closest(".tgme_widget_message_reply") == null) {
                textEl = e;
                break;
            }
        }

        String html = null;
        String text = "";
        if (textEl != null) {
            html = Jsoup.clean(textEl.html(), link, Safelist.basic());
            Element copy = textEl.clone();
            for (Element br : copy.select("br")) {
                br.replaceWith(new TextNode("\n"));
            }
            text = copy.wholeText().trim();
        }

        String image = firstImage(message);
        boolean hasPhoto = !message.select("a.tgme_widget_message_photo_wrap").isEmpty();
        boolean hasVideo = !message.select(VIDEO_SELECTOR).isEmpty();

        String title = titleOf(text, hasPhoto, hasVideo);
        String description = text.length() > MAX_DESCRIPTION ? text.substring(0, MAX_DESCRIPTION) : text;

        Instant date = null;
        Element time = message.selectFirst(".tgme_widget_message_date time[datetime]");
        if (time != null) {
            try {
                date = OffsetDateTime.parse(time.attr("datetime")).toInstant();
            } catch (Exception ignored) {
                // leave undated
            }
        }

        return new FeedEntry(
                title,
                link,
                description,
                new Content(text, html),
                link,
                image == null ? Image.NONE : new Image(image, null, null),
                Details.empty(),
                date == null ? null : TIME_FORMAT.format(date),
                date == null ? null : date.getEpochSecond());
    }

    private static String titleOf(String text, boolean hasPhoto, boolean hasVideo) {
        for (String line : text.split("\\R")) {
            String t = line.replaceAll("\\s+", " ").trim();
            if (t.isEmpty()) continue;
            if (t.length() <= MAX_TITLE) return t;
            String cut = t.substring(0, MAX_TITLE - 1);
            int space = cut.lastIndexOf(' ');
            if (space > MAX_TITLE / 3) cut = cut.substring(0, space);
            return cut.stripTrailing() + "…";
        }
        if (hasPhoto) return "Photo";
        if (hasVideo) return "Video";
        return "Post";
    }

    private static String firstImage(Element message) {
        for (String selector : new String[] {
                "a.tgme_widget_message_photo_wrap", ".tgme_widget_message_video_thumb",
                ".link_preview_image", ".link_preview_right_image"}) {
            for (Element e : message.select(selector)) {
                Matcher m = BG_IMAGE.matcher(e.attr("style"));
                if (m.find()) {
                    String url = m.group(1).trim();
                    String lower = url.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("http://") || lower.startsWith("https://")) return url;
                }
            }
        }
        return null;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
