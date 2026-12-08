package com.rss.feed.generator;

import com.rss.feed.generator.InputResolver.InputKind;
import com.rss.feed.generator.InputResolver.Resolution;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class InputResolverTelegramTest {

    @Test
    void telegramChannelLinksResolveToPreviewUrl() {
        for (String input : new String[] {"t.me/durov", "https://t.me/s/Durov", "https://telegram.me/durov/5"}) {
            Resolution r = InputResolver.classify(input, null);
            assertEquals(InputKind.TELEGRAM_CHANNEL, r.kind(), input);
            assertEquals("https://t.me/s/durov", r.feedUrl(), input);
        }
    }

    @Test
    void privateInviteLinkIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> InputResolver.classify("t.me/+invite", null));
    }
}
