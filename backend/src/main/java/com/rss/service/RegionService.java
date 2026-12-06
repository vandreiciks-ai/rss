package com.rss.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Finds the visitor's IP address (used by the rate limiters). There is no region or geolocation logic. */
@Service
public class RegionService {

    private final boolean trustCloudflare;

    public RegionService(@Value("${rss.geo.trust-cloudflare:false}") boolean trustCloudflare) {
        this.trustCloudflare = trustCloudflare;
    }

    /**
     * The visitor's IP. Behind Cloudflare the TCP peer is a Cloudflare server, so the real address comes
     * from CF-Connecting-IP; that header is only trusted when rss.geo.trust-cloudflare=true, because
     * anyone can send it when the server is reachable directly.
     */
    public String clientIp(HttpServletRequest request) {
        if (trustCloudflare) {
            String cf = request.getHeader("CF-Connecting-IP");
            if (cf != null && !cf.isBlank()) return cf.trim();
        }
        return request.getRemoteAddr();
    }
}
