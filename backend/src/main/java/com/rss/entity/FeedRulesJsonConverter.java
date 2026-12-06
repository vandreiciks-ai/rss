package com.rss.entity;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Stores a detached {@link FeedRules} as a JSON string in a single column. Null, blank or
 * malformed JSON reads back as default (unfiltered) rules.
 */
@Converter
public class FeedRulesJsonConverter implements AttributeConverter<FeedRules, String> {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    record Snapshot(boolean requireImage,
                    boolean requireDescription,
                    boolean requireDate,
                    boolean requireSecureLink,
                    boolean hideDuplicateDescriptions,
                    List<String> includeKeywords,
                    List<String> excludeKeywords,
                    Set<KeywordField> includeKeywordFields,
                    Set<KeywordField> excludeKeywordFields,
                    boolean autoCleanSourceName,
                    List<String> cleanupPatterns) {

        static Snapshot of(FeedRules r) {
            return new Snapshot(
                    r.isRequireImage(), r.isRequireDescription(), r.isRequireDate(),
                    r.isRequireSecureLink(), r.isHideDuplicateDescriptions(),
                    copy(r.getIncludeKeywords()), copy(r.getExcludeKeywords()),
                    copySet(r.rawIncludeKeywordFields()), copySet(r.rawExcludeKeywordFields()),
                    r.isAutoCleanSourceName(), copy(r.getCleanupPatterns()));
        }

        FeedRules toRules() {
            FeedRules r = new FeedRules();
            r.setRequireImage(requireImage);
            r.setRequireDescription(requireDescription);
            r.setRequireDate(requireDate);
            r.setRequireSecureLink(requireSecureLink);
            r.setHideDuplicateDescriptions(hideDuplicateDescriptions);
            r.setIncludeKeywords(includeKeywords);
            r.setExcludeKeywords(excludeKeywords);
            r.setIncludeKeywordFields(includeKeywordFields);
            r.setExcludeKeywordFields(excludeKeywordFields);
            r.setAutoCleanSourceName(autoCleanSourceName);
            r.setCleanupPatterns(cleanupPatterns);
            return r;
        }

        private static List<String> copy(List<String> l) {
            return l == null ? new ArrayList<>() : new ArrayList<>(l);
        }

        private static Set<KeywordField> copySet(Set<KeywordField> s) {
            return s == null ? new LinkedHashSet<>() : new LinkedHashSet<>(s);
        }
    }

    @Override
    public String convertToDatabaseColumn(FeedRules rules) {
        if (rules == null) return null;
        try {
            return MAPPER.writeValueAsString(Snapshot.of(rules));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize FeedRules", e);
        }
    }

    @Override
    public FeedRules convertToEntityAttribute(String json) {
        if (json == null || json.isBlank()) return new FeedRules();
        try {
            Snapshot s = MAPPER.readValue(json, Snapshot.class);
            return s == null ? new FeedRules() : s.toRules();
        } catch (Exception e) {
            return new FeedRules();
        }
    }
}
