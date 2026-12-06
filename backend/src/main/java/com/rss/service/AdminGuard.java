package com.rss.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Decides who may change the main feeds. Allowed: requests from the server machine itself
 * (rss.admin.allow-localhost, on by default), or requests with header X-Admin-Token equal to
 * rss.admin.token. If the app ever runs behind a reverse proxy on the same machine, every request
 * looks local; then set rss.admin.allow-localhost=false and use the token.
 */
@Component
public class AdminGuard {

    public static final String HEADER = "X-Admin-Token";

    private final byte[] token;
    private final boolean allowLocalhost;

    public AdminGuard(@Value("${rss.admin.token:}") String token,
                      @Value("${rss.admin.allow-localhost:true}") boolean allowLocalhost) {
        this.token = token == null || token.isBlank() ? null : token.getBytes(StandardCharsets.UTF_8);
        this.allowLocalhost = allowLocalhost;
    }

    public boolean isAdmin(HttpServletRequest request) {
        if (allowLocalhost && isLoopback(request.getRemoteAddr())) {
            return true;
        }
        String given = request.getHeader(HEADER);
        // Constant-time comparison so the token can't be guessed from response timing.
        return token != null && given != null
                && MessageDigest.isEqual(token, given.getBytes(StandardCharsets.UTF_8));
    }

    public void requireAdmin(HttpServletRequest request) {
        if (!isAdmin(request)) {
            throw new ForbiddenException("Only the site admin can change the main feeds");
        }
    }

    private static boolean isLoopback(String address) {
        try {
            return address != null && InetAddress.getByName(address).isLoopbackAddress();
        } catch (Exception e) {
            return false;
        }
    }
}
