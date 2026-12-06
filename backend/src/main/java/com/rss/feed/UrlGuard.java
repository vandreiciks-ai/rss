package com.rss.feed;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

/**
 * Basic SSRF protection for caller supplied URLs: only http/https, and no loopback,
 * private, link-local, wildcard or multicast destinations.
 */
public final class UrlGuard {

    private UrlGuard() {
    }

    public static URI validate(String url) {
        if (url == null || url.isBlank()) {
            throw new FeedException("Invalid Feed URL");
        }
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new FeedException("Invalid Feed URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new FeedException("Only http and https URLs are allowed");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new FeedException("Invalid Feed URL");
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (address.isLoopbackAddress() || address.isSiteLocalAddress()
                        || address.isLinkLocalAddress() || address.isAnyLocalAddress()
                        || address.isMulticastAddress()) {
                    throw new FeedException("URL points to a private or local address");
                }
            }
        } catch (UnknownHostException e) {
            throw new FeedException("Unknown host: " + host);
        }
        return uri;
    }
}
