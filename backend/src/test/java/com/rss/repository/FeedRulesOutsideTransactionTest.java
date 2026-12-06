package com.rss.repository;

import com.rss.entity.Feed;
import com.rss.entity.FeedRules;
import com.rss.entity.KeywordField;
import com.rss.service.FeedRulesLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression: the scheduler thread reads rules without a transaction. The snapshot returned by
 * {@link FeedRulesLoader} must be fully readable (no LazyInitializationException).
 */
@DataJpaTest
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import(FeedRulesLoader.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FeedRulesOutsideTransactionTest {

    @Autowired FeedRepository feeds;
    @Autowired FeedRulesLoader loader;

    private Long id;

    @AfterEach
    void cleanUp() {
        if (id != null) feeds.deleteById(id);
    }

    @Test
    void rulesWithDataAreReadableOutsideTransaction() {
        Feed f = new Feed();
        f.setUrl("https://rules.example/rss");
        f.setTitle("Rules");
        f.setTopic("News");
        FeedRules r = f.getRules();
        r.setRequireImage(true);
        r.setIncludeKeywords(List.of("alpha", "beta"));
        r.setExcludeKeywords(List.of("gamma"));
        r.setIncludeKeywordFields(Set.of(KeywordField.TITLE));
        r.setExcludeKeywordFields(Set.of(KeywordField.DESCRIPTION));
        r.setCleanupPatterns(List.of("| Site"));
        id = feeds.saveAndFlush(f).getId();

        FeedRules snap = loader.load(id).orElseThrow();

        assertThat(snap.isRequireImage()).isTrue();
        assertThat(snap.getIncludeKeywords()).containsExactly("alpha", "beta");
        assertThat(snap.getExcludeKeywords()).containsExactly("gamma");
        assertThat(snap.getIncludeKeywordFields()).containsExactly(KeywordField.TITLE);
        assertThat(snap.getExcludeKeywordFields()).containsExactly(KeywordField.DESCRIPTION);
        assertThat(snap.getCleanupPatterns()).containsExactly("| Site");
    }

    @Test
    void feedWithoutRuleDataReadsDefaultsOutsideTransaction() {
        Feed f = new Feed();
        f.setUrl("https://norules.example/rss");
        f.setTitle("None");
        f.setTopic("News");
        id = feeds.saveAndFlush(f).getId();

        FeedRules snap = loader.load(id).orElseThrow();

        assertThat(snap.getIncludeKeywords()).isEmpty();
        assertThat(snap.getExcludeKeywords()).isEmpty();
        assertThat(snap.getCleanupPatterns()).isEmpty();
        Set<KeywordField> defaults = Set.of(KeywordField.TITLE, KeywordField.DESCRIPTION);
        assertThat(snap.getIncludeKeywordFields()).isEqualTo(defaults);
        assertThat(snap.getExcludeKeywordFields()).isEqualTo(defaults);
        assertThat(loader.loadOrDefault(-1L).isRequireImage()).isFalse();
    }
}
