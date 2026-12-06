package com.rss.repository;

import com.rss.entity.Subscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    List<Subscription> findByVisitorIdOrderByTopicAscCreatedAtAsc(Long visitorId);

    Optional<Subscription> findByVisitorIdAndFeedId(Long visitorId, Long feedId);

    long countByVisitorId(Long visitorId);

    boolean existsByFeedId(Long feedId);

    boolean existsByVisitorIdAndTopic(Long visitorId, String topic);

    @Modifying
    @Transactional
    @Query("delete from Subscription s where s.visitorId in :visitorIds")
    int deleteByVisitorIds(@Param("visitorIds") Collection<Long> visitorIds);
}
