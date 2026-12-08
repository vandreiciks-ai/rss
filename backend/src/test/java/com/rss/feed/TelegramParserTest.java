package com.rss.feed;

import com.rss.feed.model.FeedModels.FeedEntry;
import com.rss.feed.model.FeedModels.ParsedFeed;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TelegramParserTest {

    private static final String URL = "https://t.me/s/test";

    private static final String PAGE = """
            <html><head>
            <meta property="og:title" content="Test Channel">
            <meta property="og:description" content="About the channel">
            </head><body>
            <div class="tgme_channel_info"></div>
            <div class="tgme_widget_message_wrap">
              <div class="tgme_widget_message text_not_supported_wrap js-widget_message" data-post="test/1">
                <a class="tgme_widget_message_photo_wrap" href="https://t.me/test/1"
                   style="width:100px;background-image:url('https://cdn4.telesco.pe/file/a.jpg')"></a>
                <div class="tgme_widget_message_text js-message_text">Hello world<br/>second line</div>
                <div class="tgme_widget_message_footer">
                  <a class="tgme_widget_message_date" href="https://t.me/test/1">
                    <time datetime="2025-01-01T10:00:00+00:00" class="time">10:00</time></a>
                </div>
              </div>
            </div>
            <div class="tgme_widget_message_wrap">
              <div class="tgme_widget_message service_message" data-post="test/2"></div>
            </div>
            <div class="tgme_widget_message_wrap">
              <div class="tgme_widget_message js-widget_message" data-post="test/3">
                <i class="tgme_widget_message_video_thumb"
                   style="background-image:url('https://cdn4.telesco.pe/file/v.jpg')"></i>
                <div class="tgme_widget_message_footer">
                  <a class="tgme_widget_message_date" href="https://t.me/test/3">
                    <time datetime="2025-01-02T10:00:00+00:00" class="time">10:00</time></a>
                </div>
              </div>
            </div>
            </body></html>
            """;

    private final TelegramParser parser = new TelegramParser();

    @Test
    void parsesMessagesNewestFirst() {
        ParsedFeed feed = parser.parse(PAGE.getBytes(StandardCharsets.UTF_8), URL);

        assertEquals("Test Channel", feed.info().title());
        assertEquals("https://t.me/test", feed.info().homepage());
        assertEquals(2, feed.entries().size());

        FeedEntry newest = feed.entries().get(0);
        assertEquals("https://t.me/test/3", newest.link());
        assertEquals("Video", newest.title());
        assertEquals("https://cdn4.telesco.pe/file/v.jpg", newest.image().url());

        FeedEntry older = feed.entries().get(1);
        assertEquals("Hello world", older.title());
        assertEquals("https://t.me/test/1", older.link());
        assertEquals("https://t.me/test/1", older.guid());
        assertEquals("https://cdn4.telesco.pe/file/a.jpg", older.image().url());
        assertEquals("Hello world\nsecond line", older.content().text());
        assertNotNull(older.timestamp());
        assertEquals(1735725600L, older.timestamp());
    }

    @Test
    void noMessagesWithoutChannelInfoIsAnError() {
        byte[] page = "<html><head><title>Telegram</title></head><body></body></html>".getBytes(StandardCharsets.UTF_8);
        assertThrows(FeedException.class, () -> parser.parse(page, URL));
    }

    @Test
    void channelInfoWithoutMessagesGivesEmptyFeed() {
        byte[] page = "<html><body><div class=\"tgme_channel_info\"></div></body></html>".getBytes(StandardCharsets.UTF_8);
        ParsedFeed feed = parser.parse(page, URL);
        assertEquals(0, feed.entries().size());
        assertEquals("@test", feed.info().title());
        assertNull(feed.info().description());
    }
}
