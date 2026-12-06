package com.rss.repository;

import com.rss.entity.Article;
import com.rss.entity.Feed;
import com.rss.entity.KeywordField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Validates: Requirements 6.1, 6.2, 6.3 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY)
class VisitorPrivacyRepositoryTest {

    @Autowired ArticleRepository articles;
    @Autowired FeedRepository feeds;
    @Autowired TestEntityManager em;
    @Autowired JdbcTemplate jdbc;

    Feed mainFeed;
    Feed visitorFeed;
    int seq;

    @BeforeEach
    void setUp() {
        mainFeed = feed("https://main.example/rss", "Main", "Music", true);
        visitorFeed = feed("https://visitor.example/rss", "Visitor", "Music", false);
    }

    private Feed feed(String url, String title, String topic, boolean isDefault) {
        Feed f = new Feed();
        f.setUrl(url);
        f.setTitle(title);
        f.setTopic(topic);
        f.setDefaultFeed(isDefault);
        return feeds.saveAndFlush(f);
    }

    private Article article(Feed f, String title, String image) {
        Article a = new Article();
        a.setFeedId(f.getId());
        a.setUid("uid-" + (seq++));
        a.setTitle(title);
        a.setLink("https://example.com/" + seq);
        a.setImageUrl(image);
        a.setSourceName(f.getTitle());
        a.setTopic(f.getTopic());
        a.setPublishedAt(Instant.now().minus(seq, ChronoUnit.MINUTES));
        return articles.saveAndFlush(a);
    }

    // ---- 6.1 / 6.2: the raw visitor queries are unfiltered ----
    // These are repository-level assertions only. The raw queries return every row; MyFeedService
    // applies the visitor's rules, deduplication and the per-source cap on top
    // (my-feeds-rules Requirement 3).

    @Test
    void rawVisitorQueriesReturnNearDuplicatesAndMoreThanCapFromOneSource() {
        for (int i = 0; i < 5; i++) {
            article(visitorFeed, "Star announces world tour dates", i % 2 == 0 ? "https://img/" + i : null);
        }
        List<Long> ids = List.of(visitorFeed.getId());

        assertThat(articles.findByFeeds(ids, PageRequest.of(0, 50))).hasSize(5);
        // case-when ordering runs on H2; images first
        List<Article> section = articles.findSectionByFeeds(ids, PageRequest.of(0, 50));
        assertThat(section).hasSize(5);
        assertThat(section.subList(0, 3)).allMatch(a -> a.getImageUrl() != null);
        assertThat(section.subList(3, 5)).allMatch(a -> a.getImageUrl() == null);
    }

    // ---- 6.1: main-feed queries exclude visitor-only feeds ----

    @Test
    void mainFeedQueriesExcludeVisitorOnlyFeeds() {
        Article pub = article(mainFeed, "Public story", "https://img/p");
        article(visitorFeed, "Private story", "https://img/v");
        PageRequest page = PageRequest.of(0, 50);

        assertThat(articles.findForSection("Music", page)).containsExactly(pub);
        assertThat(articles.findTopicPage("Music", page)).containsExactly(pub);
        assertThat(articles.findSourcePage("Visitor", page)).isEmpty();
        assertThat(articles.findSourcePage("Main", page)).containsExactly(pub);
        assertThat(articles.findTopicsPage(List.of("Music"), page)).containsExactly(pub);
        assertThat(articles.findForSectionByTopics(List.of("Music"), page)).containsExactly(pub);
    }

    // ---- 6.3: feed without rule data reads back with defaults ----

    @Test
    void feedWithoutRuleDataReadsBackWithDefaults() {
        jdbc.update("insert into feeds (url, title, topic, enabled) values (?, ?, ?, ?)",
                "https://legacy.example/rss", "Legacy", "News", true);
        Long id = jdbc.queryForObject("select id from feeds where url = ?", Long.class,
                "https://legacy.example/rss");
        em.clear();

        Feed f = feeds.findById(id).orElseThrow();
        var r = new com.rss.service.FeedRulesLoader(feeds).load(id).orElseThrow();
        assertThat(f.isDefaultFeed()).isTrue();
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
}
