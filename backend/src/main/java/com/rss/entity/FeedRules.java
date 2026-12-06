package com.rss.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Per-feed quality rules. Every flag is off and every list is empty by default, so a feed
 * without rule data is not filtered. The two Keyword_Fields sets read back as
 * {TITLE, DESCRIPTION} when they have no rows.
 */
@Embeddable
public class FeedRules {

    // Hide_Posts_Group
    @Column(nullable = false)
    @ColumnDefault("0")
    private boolean requireImage;

    @Column(nullable = false)
    @ColumnDefault("0")
    private boolean requireDescription;

    @Column(nullable = false)
    @ColumnDefault("0")
    private boolean requireDate;

    @Column(nullable = false)
    @ColumnDefault("0")
    private boolean requireSecureLink;

    @Column(nullable = false)
    @ColumnDefault("0")
    private boolean hideDuplicateDescriptions;

    // Whitelist / Blacklist
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "feed_include_keywords", joinColumns = @JoinColumn(name = "feed_id"))
    @OrderColumn(name = "position")
    @Column(name = "keyword", length = 100)
    private List<String> includeKeywords = new ArrayList<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "feed_exclude_keywords", joinColumns = @JoinColumn(name = "feed_id"))
    @OrderColumn(name = "position")
    @Column(name = "keyword", length = 100)
    private List<String> excludeKeywords = new ArrayList<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "feed_include_keyword_fields", joinColumns = @JoinColumn(name = "feed_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "field", length = 20)
    private Set<KeywordField> includeKeywordFields = new LinkedHashSet<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "feed_exclude_keyword_fields", joinColumns = @JoinColumn(name = "feed_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "field", length = 20)
    private Set<KeywordField> excludeKeywordFields = new LinkedHashSet<>();

    // Clean_Title_Group
    @Column(nullable = false)
    @ColumnDefault("0")
    private boolean autoCleanSourceName;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "feed_cleanup_patterns", joinColumns = @JoinColumn(name = "feed_id"))
    @OrderColumn(name = "position")
    @Column(name = "pattern", length = 100)
    private List<String> cleanupPatterns = new ArrayList<>();

    /**
     * Detached snapshot backed by plain Java collections. Call while the session is open; the
     * result can be read on any thread without a transaction.
     */
    public FeedRules copy() {
        FeedRules c = new FeedRules();
        c.requireImage = requireImage;
        c.requireDescription = requireDescription;
        c.requireDate = requireDate;
        c.requireSecureLink = requireSecureLink;
        c.hideDuplicateDescriptions = hideDuplicateDescriptions;
        c.autoCleanSourceName = autoCleanSourceName;
        c.includeKeywords = includeKeywords == null ? new ArrayList<>() : new ArrayList<>(includeKeywords);
        c.excludeKeywords = excludeKeywords == null ? new ArrayList<>() : new ArrayList<>(excludeKeywords);
        c.cleanupPatterns = cleanupPatterns == null ? new ArrayList<>() : new ArrayList<>(cleanupPatterns);
        c.includeKeywordFields = includeKeywordFields == null
                ? new LinkedHashSet<>() : new LinkedHashSet<>(includeKeywordFields);
        c.excludeKeywordFields = excludeKeywordFields == null
                ? new LinkedHashSet<>() : new LinkedHashSet<>(excludeKeywordFields);
        return c;
    }

    public static Set<KeywordField> defaultKeywordFields() {
        return EnumSet.of(KeywordField.TITLE, KeywordField.DESCRIPTION);
    }

    public boolean isRequireImage() { return requireImage; }
    public void setRequireImage(boolean v) { this.requireImage = v; }

    public boolean isRequireDescription() { return requireDescription; }
    public void setRequireDescription(boolean v) { this.requireDescription = v; }

    public boolean isRequireDate() { return requireDate; }
    public void setRequireDate(boolean v) { this.requireDate = v; }

    public boolean isRequireSecureLink() { return requireSecureLink; }
    public void setRequireSecureLink(boolean v) { this.requireSecureLink = v; }

    public boolean isHideDuplicateDescriptions() { return hideDuplicateDescriptions; }
    public void setHideDuplicateDescriptions(boolean v) { this.hideDuplicateDescriptions = v; }

    public List<String> getIncludeKeywords() { return includeKeywords; }
    public void setIncludeKeywords(List<String> v) { replace(includeKeywords, v); }

    public List<String> getExcludeKeywords() { return excludeKeywords; }
    public void setExcludeKeywords(List<String> v) { replace(excludeKeywords, v); }

    /** Selected fields, or {TITLE, DESCRIPTION} when none are stored. Returns a copy. */
    public Set<KeywordField> getIncludeKeywordFields() {
        return effective(includeKeywordFields);
    }
    public void setIncludeKeywordFields(Set<KeywordField> v) { replace(includeKeywordFields, v); }

    /** Selected fields, or {TITLE, DESCRIPTION} when none are stored. Returns a copy. */
    public Set<KeywordField> getExcludeKeywordFields() {
        return effective(excludeKeywordFields);
    }
    public void setExcludeKeywordFields(Set<KeywordField> v) { replace(excludeKeywordFields, v); }

    public boolean isAutoCleanSourceName() { return autoCleanSourceName; }
    public void setAutoCleanSourceName(boolean v) { this.autoCleanSourceName = v; }

    public List<String> getCleanupPatterns() { return cleanupPatterns; }
    public void setCleanupPatterns(List<String> v) { replace(cleanupPatterns, v); }

    /** Stored set as-is (may be empty), for persistence converters. */
    Set<KeywordField> rawIncludeKeywordFields() { return includeKeywordFields; }

    /** Stored set as-is (may be empty), for persistence converters. */
    Set<KeywordField> rawExcludeKeywordFields() { return excludeKeywordFields; }

    private static Set<KeywordField> effective(Set<KeywordField> stored) {
        if (stored == null || stored.isEmpty()) return defaultKeywordFields();
        return EnumSet.copyOf(stored);
    }

    /** Replaces contents in place so Hibernate keeps tracking the managed collection. */
    private static <T> void replace(java.util.Collection<T> target, java.util.Collection<T> source) {
        if (target == source) return;
        List<T> copy = source == null ? List.of() : new ArrayList<>(source);
        target.clear();
        target.addAll(copy);
    }
}
