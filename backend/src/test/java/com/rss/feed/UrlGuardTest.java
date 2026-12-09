package com.rss.feed;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UrlGuardTest {

    @Test
    void rejectsNonPublicAddresses() {
        String[] urls = {
                "http://100.64.1.1/", "http://0.1.2.3/", "http://198.18.0.1/", "http://240.0.0.1/",
                "http://[fd12::1]/", "http://[::ffff:10.0.0.1]/", "http://[64:ff9b::a00:1]/",
                "http://169.254.169.254/", "http://127.0.0.1/"
        };
        for (String url : urls) {
            FeedException e = assertThrows(FeedException.class, () -> UrlGuard.validate(url), url);
            org.junit.jupiter.api.Assertions.assertEquals("URL points to a private or local address", e.getMessage());
        }
    }

    @Test
    void allowsPublicAddresses() {
        assertDoesNotThrow(() -> UrlGuard.validate("http://93.184.216.34/"));
        assertDoesNotThrow(() -> UrlGuard.validate("http://[2606:4700::1111]/"));
    }
}
