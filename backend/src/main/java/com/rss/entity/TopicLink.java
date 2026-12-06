package com.rss.entity;

import jakarta.persistence.*;

import java.time.Instant;

/** An unguessable public link token for one of a visitor's My Feed topics. */
@Entity
@Table(name = "topic_links",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_topic_link_token", columnNames = "token"),
                @UniqueConstraint(name = "uk_topic_link_visitor_topic", columnNames = {"visitorId", "topic"})
        },
        indexes = @Index(name = "idx_topic_link_visitor", columnList = "visitorId"))
public class TopicLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long visitorId;

    @Column(nullable = false, length = 100)
    private String topic;

    /** 24 random bytes, URL-safe Base64 without padding (32 chars). */
    @Column(nullable = false, length = 32)
    private String token;

    @Column(nullable = false)
    private Instant createdAt;

    /** Last time the public link was served; null if never. */
    private Instant lastAccessedAt;

    public Long getId() { return id; }

    public Long getVisitorId() { return visitorId; }
    public void setVisitorId(Long visitorId) { this.visitorId = visitorId; }

    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getLastAccessedAt() { return lastAccessedAt; }
    public void setLastAccessedAt(Instant lastAccessedAt) { this.lastAccessedAt = lastAccessedAt; }
}
