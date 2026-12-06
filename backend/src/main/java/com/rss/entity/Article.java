package com.rss.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "articles",
        uniqueConstraints = @UniqueConstraint(name = "uk_article_feed_uid", columnNames = {"feedId", "uid"}),
        indexes = {
                @Index(name = "idx_article_topic_published", columnList = "topic, publishedAt"),
                @Index(name = "idx_article_published", columnList = "publishedAt"),
                @Index(name = "idx_article_source_published", columnList = "sourceName, publishedAt")
        })
public class Article {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long feedId;

    /** SHA-256 of the entry guid (or link) used to de-duplicate entries per feed. */
    @Column(nullable = false, length = 64)
    private String uid;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(nullable = false, length = 2000)
    private String link;

    @Column(length = 2000)
    private String imageUrl;

    @Column(length = 600)
    private String summary;

    @Column(nullable = false, length = 200)
    private String sourceName;

    /** Host name of the article link, used by the UI to show a favicon. */
    @Column(length = 255)
    private String sourceDomain;

    @Column(nullable = false, length = 100)
    private String topic;

    @Column(nullable = false)
    private Instant publishedAt;

    /** True when publishedAt came from the feed entry's own timestamp; null for rows stored before this column existed. */
    @Column
    private Boolean dateFromFeed;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getFeedId() { return feedId; }
    public void setFeedId(Long feedId) { this.feedId = feedId; }

    public String getUid() { return uid; }
    public void setUid(String uid) { this.uid = uid; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getLink() { return link; }
    public void setLink(String link) { this.link = link; }

    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = sourceName; }

    public String getSourceDomain() { return sourceDomain; }
    public void setSourceDomain(String sourceDomain) { this.sourceDomain = sourceDomain; }

    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }

    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }

    public Boolean getDateFromFeed() { return dateFromFeed; }
    public void setDateFromFeed(Boolean dateFromFeed) { this.dateFromFeed = dateFromFeed; }
}
