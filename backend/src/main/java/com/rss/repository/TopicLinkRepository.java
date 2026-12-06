package com.rss.repository;

import com.rss.entity.TopicLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Optional;

public interface TopicLinkRepository extends JpaRepository<TopicLink, Long> {

    Optional<TopicLink> findByToken(String token);

    Optional<TopicLink> findByVisitorIdAndTopic(Long visitorId, String topic);

    @Modifying
    @Transactional
    @Query("delete from TopicLink t where t.visitorId in :visitorIds")
    int deleteByVisitorIds(@Param("visitorIds") Collection<Long> visitorIds);
}
