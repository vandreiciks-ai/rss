package com.rss.dto;

import com.rss.entity.FeedRules;
import com.rss.entity.KeywordField;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The editable rules of a main feed. Reading applies the {TITLE, DESCRIPTION} default when no
 * Keyword_Fields are stored.
 */
public record FeedRulesDto(
        boolean requireImage,
        boolean requireDescription,
        boolean requireDate,
        boolean requireSecureLink,
        boolean hideDuplicateDescriptions,
        List<String> includeKeywords,
        Set<KeywordField> includeKeywordFields,
        List<String> excludeKeywords,
        Set<KeywordField> excludeKeywordFields,
        boolean autoCleanSourceName,
        List<String> cleanupPatterns) {

    public static FeedRulesDto from(FeedRules r) {
        return new FeedRulesDto(
                r.isRequireImage(), r.isRequireDescription(), r.isRequireDate(),
                r.isRequireSecureLink(), r.isHideDuplicateDescriptions(),
                new ArrayList<>(r.getIncludeKeywords()), new LinkedHashSet<>(r.getIncludeKeywordFields()),
                new ArrayList<>(r.getExcludeKeywords()), new LinkedHashSet<>(r.getExcludeKeywordFields()),
                r.isAutoCleanSourceName(), new ArrayList<>(r.getCleanupPatterns()));
    }
}
