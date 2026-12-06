package com.rss.service;

import com.rss.dto.FeedRulesDto;
import com.rss.entity.FeedRules;
import com.rss.entity.KeywordField;

import java.util.List;
import java.util.Set;

/** Shared validation for feed rules submitted by the admin and by visitors. */
public final class FeedRulesValidation {

    private static final int MAX_LIST_ENTRIES = 50;
    private static final int MAX_ENTRY_LENGTH = 100;

    private FeedRulesValidation() {}

    /**
     * Validates the submitted rules and returns a new populated {@link FeedRules}. Nothing is
     * persisted. When {@code hideDuplicateDescriptionsAllowed} is false the flag is forced off.
     */
    public static FeedRules validateAndBuild(FeedRulesDto dto, boolean hideDuplicateDescriptionsAllowed) {
        if (dto == null) throw new IllegalArgumentException("Rules are required");

        List<String> include = cleanList("Whitelist keywords", dto.includeKeywords());
        List<String> exclude = cleanList("Blacklist keywords", dto.excludeKeywords());
        List<String> patterns = cleanList("Cleanup patterns", dto.cleanupPatterns());
        Set<KeywordField> includeFields = dto.includeKeywordFields() == null
                ? Set.of() : dto.includeKeywordFields();
        Set<KeywordField> excludeFields = dto.excludeKeywordFields() == null
                ? Set.of() : dto.excludeKeywordFields();
        if (!include.isEmpty() && includeFields.isEmpty()) {
            throw new IllegalArgumentException("Whitelist keywords need at least one 'Apply To' field");
        }
        if (!exclude.isEmpty() && excludeFields.isEmpty()) {
            throw new IllegalArgumentException("Blacklist keywords need at least one 'Apply To' field");
        }

        FeedRules r = new FeedRules();
        r.setRequireImage(dto.requireImage());
        r.setRequireDescription(dto.requireDescription());
        r.setRequireDate(dto.requireDate());
        r.setRequireSecureLink(dto.requireSecureLink());
        r.setHideDuplicateDescriptions(hideDuplicateDescriptionsAllowed && dto.hideDuplicateDescriptions());
        r.setIncludeKeywords(include);
        r.setExcludeKeywords(exclude);
        r.setIncludeKeywordFields(includeFields);
        r.setExcludeKeywordFields(excludeFields);
        r.setAutoCleanSourceName(dto.autoCleanSourceName());
        r.setCleanupPatterns(patterns);
        return r;
    }

    private static List<String> cleanList(String label, List<String> raw) {
        List<String> clean = FeedRuleEngine.sanitizeList(raw);
        if (clean.size() > MAX_LIST_ENTRIES) {
            throw new IllegalArgumentException(label + ": at most " + MAX_LIST_ENTRIES + " entries allowed");
        }
        for (String s : clean) {
            if (s.length() > MAX_ENTRY_LENGTH) {
                throw new IllegalArgumentException(
                        label + ": each entry can be at most " + MAX_ENTRY_LENGTH + " characters");
            }
        }
        return clean;
    }
}
