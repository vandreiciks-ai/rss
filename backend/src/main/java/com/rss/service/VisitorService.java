package com.rss.service;

import com.rss.entity.Visitor;
import com.rss.repository.VisitorRepository;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Anonymous visitors without login. The browser keeps a random 256-bit token in an HttpOnly cookie;
 * the database keeps only its SHA-256 hash. SameSite=Lax stops other sites from sending the cookie
 * with cross-site POST/DELETE requests (basic CSRF protection).
 */
@Service
public class VisitorService {

    public static final String COOKIE = "rss_vid";
    private static final Duration COOKIE_AGE = Duration.ofDays(365);
    private static final Duration LAST_SEEN_RESOLUTION = Duration.ofHours(1);

    private final VisitorRepository visitorRepository;
    private final SecureRandom random = new SecureRandom();

    public VisitorService(VisitorRepository visitorRepository) {
        this.visitorRepository = visitorRepository;
    }

    /** The visitor for this request, if the browser sent a known cookie. Never creates one. */
    public Optional<Visitor> current(HttpServletRequest request) {
        return tokenFrom(request)
                .flatMap(token -> visitorRepository.findByTokenHash(hash(token)))
                .map(this::touch);
    }

    /** The visitor for this request; creates a new one and sets the cookie when there is none. */
    public Visitor currentOrCreate(HttpServletRequest request, HttpServletResponse response) {
        return current(request).orElseGet(() -> create(request, response));
    }

    private Visitor create(HttpServletRequest request, HttpServletResponse response) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        Instant now = Instant.now();
        Visitor visitor = new Visitor();
        visitor.setTokenHash(hash(token));
        visitor.setCreatedAt(now);
        visitor.setLastSeenAt(now);
        visitor = visitorRepository.save(visitor);

        String path = request.getContextPath() == null || request.getContextPath().isEmpty()
                ? "/" : request.getContextPath();
        ResponseCookie cookie = ResponseCookie.from(COOKIE, token)
                .httpOnly(true)
                .secure(request.isSecure())
                .sameSite("Lax")
                .path(path)
                .maxAge(COOKIE_AGE)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return visitor;
    }

    private Visitor touch(Visitor visitor) {
        Instant now = Instant.now();
        if (visitor.getLastSeenAt().isBefore(now.minus(LAST_SEEN_RESOLUTION))) {
            visitor.setLastSeenAt(now);
            visitor = visitorRepository.save(visitor);
        }
        return visitor;
    }

    private static Optional<String> tokenFrom(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return Optional.empty();
        for (Cookie c : cookies) {
            // A real token is 43 base64url characters; ignore anything else.
            if (COOKIE.equals(c.getName()) && c.getValue() != null && c.getValue().matches("[A-Za-z0-9_-]{43}")) {
                return Optional.of(c.getValue());
            }
        }
        return Optional.empty();
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
