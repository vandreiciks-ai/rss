package com.rss.repository;

import com.rss.entity.Article;
import com.rss.entity.Feed;
import com.rss.entity.FeedRules;
import com.rss.entity.KeywordField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Requirements 6.1-6.3: the raw visitor repository queries are unfiltered (no dedup, cap or rules;
 * MyFeedService now applies rules, dedup and the cap, my-feeds-rules Requirement 3), main-feed
 * queries never return visitor-only feeds, and a feed row without rule data reads back with defaults.
 */
@DataJpaTest
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class VisitorPrivacyAndDefaultsTest {

    @Autowired ArticleRepository articles;
    @Autowired FeedRepository feeds;
    @Autowired JdbcTemplate jdbc;

    private Long mainFeedId;
    private Long visitorFeedId;
    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void setUp() {
        mainFeedId = feeds.save(feed("https://main.example/rss", "Main", "Sport", true)).getId();
        visitorFeedId = feeds.save(feed("https://visitor.example/rss", "Mine", "Sport", false)).getId();
    }

    private static Feed feed(String url, String title, String topic, boolean main) {
        Feed f = new Feed();
        f.setUrl(url);
        f.setTitle(title);
        f.setTopic(topic);
        f.setDefaultFeed(main);
        return f;
    }

    private Article article(Long feedId, String uid, String title, String source, String image, int minutesAgo) {
        Article a = new Article();
        a.setFeedId(feedId);
        a.setUid(uid);
        a.setTitle(title);
        a.setLink("https://example.com/" + uid);
        a.setImageUrl(image);
        a.setSourceName(source);
        a.setTopic("Sport");
        a.setPublishedAt(now.minus(minutesAgo, ChronoUnit.MINUTES));
        return articles.save(a);
    }

    // ---- 6.1: the raw repository queries are unfiltered ---------------------------------------

    @Test
    void rawVisitorQueriesKeepNearDuplicatesAndDoNotCapPerSource() {
        // Identical titles and four cards from one source: the raw queries do not dedup or cap.
        // The displayed result is produced by MyFeedService, which applies rules, dedup and the cap.
        for (int i = 0; i < 4; i++) {
            article(visitorFeedId, "v" + i, "Latvia wins hockey match tonight", "Mine", "https://img/" + i, i);
        }
        List<Long> ids = List.of(visitorFeedId);

        assertThat(articles.findByFeeds(ids, PageRequest.of(0, 10))).hasSize(4);
        assertThat(articles.findSectionByFeeds(ids, PageRequest.of(0, 10))).hasSize(4);
    }

    @Test
    void visitorQueriesReturnOnlyRequestedFeedsInExistingOrder() {
        article(mainFeedId, "m1", "Main story", "Main", null, 1);
        Article older = article(visitorFeedId, "v1", "Older", "Mine", null, 30);
        Article newer = article(visitorFeedId, "v2", "Newer", "Mine", null, 5);
        Article withImage = article(visitorFeedId, "v3", "With image", "Mine", "https://img/x", 60);

        List<Article> byDate = articles.findByFeeds(List.of(visitorFeedId), PageRequest.of(0, 10));
        assertThat(byDate).extracting(Article::getId)
                .containsExactly(newer.getId(), older.getId(), withImage.getId());

        List<Article> section = articles.findSectionByFeeds(List.of(visitorFeedId), PageRequest.of(0, 10));
        assertThat(section).extracting(Article::getId)
                .containsExactly(withImage.getId(), newer.getId(), older.getId());
    }

    // ---- 6.2: main-feed queries exclude visitor-only feeds ------------------------------------

    @Test
    void mainFeedQueriesExcludeVisitorOnlyFeeds() {
        Article main = article(mainFeedId, "m1", "Main story", "Main Source", "https://img/m", 10);
        article(visitorFeedId, "v1", "Private story", "Main Source", "https://img/v", 1);
        PageRequest page = PageRequest.of(0, 10);

        assertThat(articles.findForSection("Sport", page)).extracting(Article::getId).containsExactly(main.getId());
        assertThat(articles.findTopicPage("Sport", page)).extracting(Article::getId).containsExactly(main.getId());
        assertThat(articles.findSourcePage("Main Source", page)).extracting(Article::getId)
                .containsExactly(main.getId());
        assertThat(articles.findTopicsPage(List.of("Sport"), page)).extracting(Article::getId)
                .containsExactly(main.getId());
        assertThat(articles.findForSectionByTopics(List.of("Sport"), page)).extracting(Article::getId)
                .containsExactly(main.getId());
    }

    // ---- 6.3: a feed row without rule data reads back with defaults ---------------------------

    @Test
    void feedRowWithoutRuleDataReadsBackWithDefaults() {
        jdbc.update("insert into feeds (url, title, topic, enabled) values (?, ?, ?, ?)",
                "https://legacy.example/rss", "Legacy", "World", true);
        Long id = jdbc.queryForObject("select id from feeds where url = ?", Long.class,
                "https://legacy.example/rss");
        feeds.flush();

        Optional<Feed> found = feeds.findById(id);
        assertThat(found).isPresent();
        assertThat(found.get().isDefaultFeed()).isTrue();

        FeedRules r = new com.rss.service.FeedRulesLoader(feeds).load(id).orElseThrow();
        assertThat(r.isRequireImage()).isFalse();
        assertThat(r.isRequireDescription()).isFalse();
        assertThat(r.isRequireDate()).isFalse();
        assertThat(r.isRequireSecureLink()).isFalse();
        assertThat(r.isHideDuplicateDescriptions()).isFalse();
        assertThat(r.isAutoCleanSourceName()).isFalse();
        assertThat(r.getIncludeKeywords()).isEmpty();
        assertThat(r.getExcludeKeywords()).isEmpty();
        assertThat(r.getCleanupPatterns()).isEmpty();
        Set<KeywordField> expected = Set.of(KeywordField.TITLE, KeywordField.DESCRIPTION);
        assertThat(r.getIncludeKeywordFields()).isEqualTo(expected);
        assertThat(r.getExcludeKeywordFields()).isEqualTo(expected);
    }
}
