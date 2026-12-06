package com.rss.repository;

import com.rss.entity.Visitor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface VisitorRepository extends JpaRepository<Visitor, Long> {

    Optional<Visitor> findByTokenHash(String tokenHash);

    @Query("select v.id from Visitor v where v.lastSeenAt < :cutoff")
    List<Long> findIdsInactiveSince(@Param("cutoff") Instant cutoff);
}
