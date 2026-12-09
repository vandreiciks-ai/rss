package com.rss.feed;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

/**
 * Basic SSRF protection for caller supplied URLs: only http/https, and no loopback,
 * private, link-local, wildcard or multicast destinations.
 */
public final class UrlGuard {

    static {
        // Same DNS cache settings as RssApplication.main (main is not called on an external Tomcat).
        // Keeps the address checked here identical to the one the HTTP client connects to for 60 s.
        // Idempotent; has no effect if the JVM already resolved a name and fixed the policy.
        java.security.Security.setProperty("networkaddress.cache.ttl", "60");
        java.security.Security.setProperty("networkaddress.cache.negative.ttl", "10");
    }

    private UrlGuard() {
    }

    /** True for loopback, private, reserved, documentation, carrier-grade NAT and other non-public addresses. */
    static boolean isBlocked(InetAddress a) {
        if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()
                || a.isAnyLocalAddress() || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (b.length == 4) {
            return isBlockedV4(b[0] & 0xFF, b[1] & 0xFF, b[2] & 0xFF);
        }
        if (b.length == 16) {
            if ((b[0] & 0xFE) == 0xFC) { // fc00::/7 unique local
                return true;
            }
            if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x0d && (b[3] & 0xFF) == 0xb8) { // 2001:db8::/32
                return true;
            }
            boolean zeroPrefix80 = true;
            for (int i = 0; i < 10; i++) {
                zeroPrefix80 &= b[i] == 0;
            }
            // ::a.b.c.d (IPv4-compatible) and ::ffff:a.b.c.d (mapped; Java normally returns Inet4Address for these)
            boolean compatible = zeroPrefix80 && b[10] == 0 && b[11] == 0;
            boolean mapped = zeroPrefix80 && (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
            // 64:ff9b::/96 NAT64
            boolean nat64 = b[0] == 0x00 && b[1] == 0x64 && (b[2] & 0xFF) == 0xFF && (b[3] & 0xFF) == 0x9B;
            for (int i = 4; i < 12 && nat64; i++) {
                nat64 = b[i] == 0;
            }
            if (compatible || mapped || nat64) {
                return isBlockedV4(b[12] & 0xFF, b[13] & 0xFF, b[14] & 0xFF);
            }
        }
        return false;
    }

    private static boolean isBlockedV4(int o1, int o2, int o3) {
        if (o1 == 0 || o1 == 10 || o1 == 127 || o1 >= 240) { // 0/8, private, loopback, 240/4
            return true;
        }
        return (o1 == 100 && (o2 & 0xC0) == 64)                   // 100.64.0.0/10
                || (o1 == 169 && o2 == 254)                       // link-local
                || (o1 == 172 && (o2 & 0xF0) == 16)               // 172.16/12
                || (o1 == 192 && o2 == 168)                       // 192.168/16
                || (o1 == 192 && o2 == 0 && (o3 == 0 || o3 == 2)) // 192.0.0.0/24, 192.0.2.0/24
                || (o1 == 198 && (o2 & 0xFE) == 18)               // 198.18.0.0/15
                || (o1 == 198 && o2 == 51 && o3 == 100)           // 198.51.100.0/24
                || (o1 == 203 && o2 == 0 && o3 == 113);           // 203.0.113.0/24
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
                if (isBlocked(address)) {
                    throw new FeedException("URL points to a private or local address");
                }
            }
        } catch (UnknownHostException e) {
            throw new FeedException("Unknown host: " + host);
        }
        return uri;
    }
}
