package com.rss.feed;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TelegramChannelTest {

    private static Optional<String> channel(String url) {
        return TelegramChannel.channelFromUrl(URI.create(url));
    }

    @Test
    void extractsChannelNameFromPublicLinks() {
        assertEquals(Optional.of("durov"), channel("https://t.me/durov"));
        assertEquals(Optional.of("durov"), channel("https://t.me/s/durov"));
        assertEquals(Optional.of("durov"), channel("https://telegram.me/Durov/123"));
        assertEquals(Optional.of("durov"), channel("https://www.t.me/durov/"));
    }

    @Test
    void rejectsPrivateReservedAndInvalidLinks() {
        assertTrue(channel("https://t.me/+abc").isEmpty());
        assertTrue(channel("https://t.me/joinchat/abc").isEmpty());
        assertTrue(channel("https://t.me/c/123/4").isEmpty());
        assertTrue(channel("https://t.me/addstickers/x").isEmpty());
        assertTrue(channel("https://t.me/ab").isEmpty());
        assertTrue(channel("https://example.com/durov").isEmpty());
    }

    @Test
    void detectsPrivateLinks() {
        assertTrue(TelegramChannel.isPrivateLink(URI.create("https://t.me/+abc")));
        assertTrue(TelegramChannel.isPrivateLink(URI.create("https://t.me/joinchat/abc")));
        assertTrue(TelegramChannel.isPrivateLink(URI.create("https://t.me/c/123/4")));
        assertFalse(TelegramChannel.isPrivateLink(URI.create("https://t.me/durov")));
    }

    @Test
    void previewUrlRecognition() {
        assertEquals("https://t.me/s/durov", TelegramChannel.previewUrl("Durov"));
        assertTrue(TelegramChannel.isPreviewUrl("https://t.me/s/durov"));
        assertFalse(TelegramChannel.isPreviewUrl("https://t.me/durov"));
        assertFalse(TelegramChannel.isPreviewUrl("https://t.me/s/durov?before=5"));
    }
}
