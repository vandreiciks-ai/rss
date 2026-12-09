package com.rss.controller;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GenerateControllerPreviewTest {

    @Test
    void httpOrNullKeepsOnlyHttpLinks() {
        assertEquals("https://example.com/a", GenerateController.httpOrNull(" https://example.com/a "));
        assertEquals("HTTP://example.com", GenerateController.httpOrNull("HTTP://example.com"));
        assertNull(GenerateController.httpOrNull("javascript:alert(1)"));
        assertNull(GenerateController.httpOrNull("data:image/png;base64,AAAA"));
        assertNull(GenerateController.httpOrNull("//example.com"));
        assertNull(GenerateController.httpOrNull(null));
    }
}
