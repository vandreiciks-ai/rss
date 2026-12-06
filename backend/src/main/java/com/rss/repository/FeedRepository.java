package com.rss.repository;

import com.rss.entity.Feed;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FeedRepository extends JpaRepository<Feed, Long> {

    boolean existsByUrl(String url);

    Optional<Feed> findByUrl(String url);

    /** All enabled feeds (main and visitor-added) for the scheduled refresh. */
    List<Feed> findByEnabledTrue();

    /** Enabled feeds that at least one visitor follows: the only feeds the scheduled refresh fetches. */
    @Query("select f from Feed f where f.enabled = true and exists (select s.id from Subscription s where s.feedId = f.id)")
    List<Feed> findFeedsToRefresh();

    /** Main feeds that are enabled; their topics are the public sections. */
    List<Feed> findByEnabledTrueAndDefaultFeedTrue();

    /** Main feeds only, for the admin "Manage feeds" list. Visitor feeds stay private. */
    List<Feed> findByDefaultFeedTrueOrderByTopicAscTitleAsc();

    /** Visitor-added feeds that nobody follows any more. */
    @Query("select f.id from Feed f where f.defaultFeed = false "
            + "and not exists (select s.id from Subscription s where s.feedId = f.id)")
    List<Long> findOrphanVisitorFeedIds();
}
