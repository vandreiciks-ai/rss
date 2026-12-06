package com.rss.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * An anonymous visitor, identified by a random token in a cookie. Only the SHA-256 hash of the
 * token is stored, so a copy of the database cannot be used to impersonate visitors.
 */
@Entity
@Table(name = "visitors",
        uniqueConstraints = @UniqueConstraint(name = "uk_visitor_token", columnNames = "tokenHash"),
        indexes = @Index(name = "idx_visitor_last_seen", columnList = "lastSeenAt"))
public class Visitor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String tokenHash;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant lastSeenAt;

    public Long getId() { return id; }

    public String getTokenHash() { return tokenHash; }
    public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }
}
