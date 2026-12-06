package com.rss.controller;

import jakarta.servlet.http.HttpServletRequest;

/** Absolute URL helpers shared by controllers that emit links. */
public final class SiteUrls {

    private SiteUrls() {
    }

    /** rss.site.base-url when set (recommended for production), otherwise taken from the request. No trailing slash. */
    public static String baseUrl(HttpServletRequest request, String configuredBaseUrl) {
        String configured = configuredBaseUrl == null ? "" : configuredBaseUrl.trim().replaceAll("/+$", "");
        if (!configured.isEmpty()) return configured;
        String scheme = request.getScheme();
        int port = request.getServerPort();
        boolean defaultPort = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
        return scheme + "://" + request.getServerName() + (defaultPort ? "" : ":" + port) + request.getContextPath();
    }
}
