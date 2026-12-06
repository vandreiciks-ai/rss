package com.rss.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "feeds", uniqueConstraints = @UniqueConstraint(name = "uk_feed_url", columnNames = "url"))
public class Feed {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 500)
    private String url;

    /** Display name of the source, e.g. "Rolling Stone". */
    @Column(nullable = false, length = 200)
    private String title;

    /** Topic section the feed belongs to, e.g. "Music". */
    @Column(nullable = false, length = 100)
    private String topic;

    @Column(nullable = false)
    private boolean enabled = true;

    /**
     * true = main feed shown to everyone; false = added by a visitor and only shown to its subscribers.
     * The column default of 1 turns every feed that existed before this column into a main feed.
     */
    @Column(name = "is_default", nullable = false)
    @org.hibernate.annotations.ColumnDefault("1")
    private boolean defaultFeed = true;

    private Instant lastFetchedAt;

    @Column(length = 500)
    private String lastError;

    /** Quality rules; defaults apply no filtering. */
    @Embedded
    private FeedRules rules = new FeedRules();

    public FeedRules getRules() {
        if (rules == null) rules = new FeedRules();
        return rules;
    }
    public void setRules(FeedRules rules) { this.rules = rules == null ? new FeedRules() : rules; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public boolean isDefaultFeed() { return defaultFeed; }
    public void setDefaultFeed(boolean defaultFeed) { this.defaultFeed = defaultFeed; }

    public Instant getLastFetchedAt() { return lastFetchedAt; }
    public void setLastFetchedAt(Instant lastFetchedAt) { this.lastFetchedAt = lastFetchedAt; }

    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
}
