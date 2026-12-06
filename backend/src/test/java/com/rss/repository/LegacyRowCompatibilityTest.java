package com.rss.repository;

import com.rss.entity.Article;
import com.rss.entity.FeedRules;
import com.rss.entity.KeywordField;
import com.rss.entity.Subscription;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * my-feeds-rules Compatibility 3: rows written before the {@code rules} and {@code date_from_feed}
 * columns existed read back as default (unfiltered) rules and a null flag.
 */
@DataJpaTest
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class LegacyRowCompatibilityTest {

    @Autowired SubscriptionRepository subscriptions;
    @Autowired ArticleRepository articles;
    @Autowired TestEntityManager em;
    @Autowired JdbcTemplate jdbc;

    @Test
    void subscriptionWithNullRulesReadsBackAsDefaultRules() {
        jdbc.update("insert into subscriptions (visitor_id, feed_id, topic, created_at) values (?, ?, ?, ?)",
                1L, 2L, "My feeds", Timestamp.from(Instant.now()));
        Long id = jdbc.queryForObject("select id from subscriptions where visitor_id = ? and feed_id = ?",
                Long.class, 1L, 2L);
        em.clear();

        Subscription s = subscriptions.findById(id).orElseThrow();
        FeedRules r = s.getRules();

        assertThat(r).isNotNull();
        assertThat(r.isRequireImage()).isFalse();
        assertThat(r.isRequireDescription()).isFalse();
        assertThat(r.isRequireDate()).isFalse();
        assertThat(r.isRequireSecureLink()).isFalse();
        assertThat(r.isHideDuplicateDescriptions()).isFalse();
        assertThat(r.isAutoCleanSourceName()).isFalse();
        assertThat(r.getIncludeKeywords()).isEmpty();
        assertThat(r.getExcludeKeywords()).isEmpty();
        assertThat(r.getCleanupPatterns()).isEmpty();
        Set<KeywordField> defaults = Set.of(KeywordField.TITLE, KeywordField.DESCRIPTION);
        assertThat(r.getIncludeKeywordFields()).isEqualTo(defaults);
        assertThat(r.getExcludeKeywordFields()).isEqualTo(defaults);
    }

    @Test
    void articleWithoutDateFromFeedReadsBackAsNull() {
        jdbc.update("insert into articles (feed_id, uid, title, link, source_name, topic, published_at) "
                        + "values (?, ?, ?, ?, ?, ?, ?)",
                1L, "legacy-uid", "Legacy title", "https://example.com/legacy", "Legacy", "News",
                Timestamp.from(Instant.now()));
        Long id = jdbc.queryForObject("select id from articles where uid = ?", Long.class, "legacy-uid");
        em.clear();

        Article a = articles.findById(id).orElseThrow();

        assertThat(a.getDateFromFeed()).isNull();
    }
}
