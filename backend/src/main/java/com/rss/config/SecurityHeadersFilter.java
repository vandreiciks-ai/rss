package com.rss.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Adds browser security headers to every response (only those not already set). */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    static final String DEFAULT_CSP = String.join("; ",
            "default-src 'self'",
            "script-src 'self' https://*.googletagmanager.com",
            "style-src 'self' 'unsafe-inline'",
            "img-src 'self' data: https: http:",
            "connect-src 'self' https://*.google-analytics.com https://*.analytics.google.com https://*.googletagmanager.com https://*.g.doubleclick.net https://*.google.com",
            "font-src 'self' data:",
            "frame-ancestors 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            "object-src 'none'");

    private final String csp;
    private final boolean hstsEnabled;

    public SecurityHeadersFilter(
            @Value("${rss.security.csp:}") String csp,
            @Value("${rss.security.hsts-enabled:true}") boolean hstsEnabled) {
        this.csp = csp == null || csp.isBlank() ? DEFAULT_CSP : csp;
        this.hstsEnabled = hstsEnabled;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        set(response, "X-Content-Type-Options", "nosniff");
        set(response, "X-Frame-Options", "DENY");
        set(response, "Referrer-Policy", "strict-origin-when-cross-origin");
        set(response, "Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()");
        if (hstsEnabled && request.isSecure()) {
            set(response, "Strict-Transport-Security", "max-age=31536000");
        }
        set(response, "Content-Security-Policy", csp);
        chain.doFilter(request, response);
    }

    private static void set(HttpServletResponse response, String name, String value) {
        if (!response.containsHeader(name)) {
            response.setHeader(name, value);
        }
    }
}
