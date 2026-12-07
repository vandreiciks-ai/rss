package com.rss.entity;

import jakarta.persistence.*;

import java.time.Instant;

/** A visitor follows a feed. Many visitors can follow the same feed; it is fetched only once. */
@Entity
@Table(name = "subscriptions",
        uniqueConstraints = @UniqueConstraint(name = "uk_subscription_visitor_feed", columnNames = {"visitorId", "feedId"}),
        indexes = @Index(name = "idx_subscription_feed", columnList = "feedId"))
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long visitorId;

    @Column(nullable = false)
    private Long feedId;

    /** The visitor's own name for the source; null means use the feed's title. */
    @Column(length = 200)
    private String title;

    /** The visitor's own group on their home page, e.g. "My feeds" or "Football". */
    @Column(nullable = false, length = 100)
    private String topic;

    @Column(nullable = false)
    private Instant createdAt;

    /** The visitor's own order (1 = first); null for rows created before ordering existed. */
    @Column(name = "sort_order")
    private Integer sortOrder;

    /**
     * The visitor's own quality rules, stored as JSON in one column. FeedRules is also an
     * @Embeddable, so @Basic makes explicit that this is a converted basic attribute.
     */
    @Basic
    @Convert(converter = FeedRulesJsonConverter.class)
    @Column(name = "rules", length = 4000)
    private FeedRules rules = new FeedRules();

    public Long getId() { return id; }

    public Long getVisitorId() { return visitorId; }
    public void setVisitorId(Long visitorId) { this.visitorId = visitorId; }

    public Long getFeedId() { return feedId; }
    public void setFeedId(Long feedId) { this.feedId = feedId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }

    public FeedRules getRules() {
        if (rules == null) rules = new FeedRules();
        return rules;
    }
    public void setRules(FeedRules rules) { this.rules = rules == null ? new FeedRules() : rules; }
}
