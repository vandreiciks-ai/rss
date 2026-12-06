package com.rss.repository;

import com.rss.entity.Article;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Public queries (sections, topic and source pages) only return articles of main feeds
 * ({@code Feed.defaultFeed = true}); feeds added by visitors are private to their subscribers.
 */
public interface ArticleRepository extends JpaRepository<Article, Long> {

    String MAIN_FEEDS = "a.feedId in (select f.id from Feed f where f.defaultFeed = true)";

    boolean existsByFeedIdAndUid(Long feedId, String uid);

    @Query("select a.uid from Article a where a.feedId = :feedId and a.uid in :uids")
    List<String> findExistingUids(@Param("feedId") Long feedId, @Param("uids") Collection<String> uids);

    /** Summaries of a feed's stored articles published after the cutoff (for duplicate-description checks). */
    @Query("select a.summary from Article a where a.feedId = :feedId and a.summary is not null "
            + "and a.publishedAt > :cutoff")
    List<String> findSummariesByFeedSince(@Param("feedId") Long feedId, @Param("cutoff") Instant cutoff);

    /** Topic page. Id as tie-breaker keeps paging stable when several articles share a timestamp. */
    @Query("select a from Article a where a.topic = :topic and " + MAIN_FEEDS
            + " order by a.publishedAt desc, a.id desc")
    List<Article> findTopicPage(@Param("topic") String topic, Pageable pageable);

    /** Source page: all articles from one source (e.g. "The New York Times") across every topic. */
    @Query("select a from Article a where a.sourceName = :source and " + MAIN_FEEDS
            + " order by a.publishedAt desc, a.id desc")
    List<Article> findSourcePage(@Param("source") String source, Pageable pageable);

    /** Home section: newest articles that have an image first, so the cards look complete. */
    @Query("select a from Article a where a.topic = :topic and " + MAIN_FEEDS + " order by "
            + "case when a.imageUrl is null then 1 else 0 end, a.publishedAt desc")
    List<Article> findForSection(@Param("topic") String topic, Pageable pageable);

    /** Keyword topic page: articles of several source topics, same order as {@link #findTopicPage}. */
    @Query("select a from Article a where a.topic in :topics and " + MAIN_FEEDS
            + " order by a.publishedAt desc, a.id desc")
    List<Article> findTopicsPage(@Param("topics") Collection<String> topics, Pageable pageable);

    /** Keyword topic section: articles of several source topics, same order as {@link #findForSection}. */
    @Query("select a from Article a where a.topic in :topics and " + MAIN_FEEDS + " order by "
            + "case when a.imageUrl is null then 1 else 0 end, a.publishedAt desc")
    List<Article> findForSectionByTopics(@Param("topics") Collection<String> topics, Pageable pageable);

    /** Sitemap: newest article date per topic of main feeds. Rows are [topic, Instant]. */
    @Query("select a.topic, max(a.publishedAt) from Article a where " + MAIN_FEEDS + " group by a.topic")
    List<Object[]> newestByTopic();

    /** Sitemap: newest article date per source of main feeds. Rows are [sourceName, Instant]. */
    @Query("select a.sourceName, max(a.publishedAt) from Article a where " + MAIN_FEEDS + " group by a.sourceName")
    List<Object[]> newestBySource();

    /** A visitor's articles from the given feeds, newest first. */
    @Query("select a from Article a where a.feedId in :feedIds order by a.publishedAt desc, a.id desc")
    List<Article> findByFeeds(@Param("feedIds") Collection<Long> feedIds, Pageable pageable);

    /** A visitor's home section: articles with an image first, then newest. */
    @Query("select a from Article a where a.feedId in :feedIds order by "
            + "case when a.imageUrl is null then 1 else 0 end, a.publishedAt desc")
    List<Article> findSectionByFeeds(@Param("feedIds") Collection<Long> feedIds, Pageable pageable);

    /** Moves a feed's stored articles to its new topic and source name (used when defaults change). */
    @Modifying
    @Transactional
    @Query("update Article a set a.topic = :topic, a.sourceName = :source where a.feedId = :feedId")
    int retag(@Param("feedId") Long feedId, @Param("topic") String topic, @Param("source") String source);

    @Modifying
    @Transactional
    long deleteByFeedId(Long feedId);

    @Modifying
    @Transactional
    long deleteByPublishedAtBefore(Instant cutoff);
}
