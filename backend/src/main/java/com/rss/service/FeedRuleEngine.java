package com.rss.service;

import com.rss.entity.FeedRules;
import com.rss.entity.KeywordField;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Pure per-feed rule decisions and title transforms. All text matching is literal and
 * case-insensitive; no regular expressions are used.
 */
public final class FeedRuleEngine {

    /** Title_Separators (Requirement glossary). */
    static final List<String> TITLE_SEPARATORS = List.of(" - ", " | ", " : ", " \u2013 ", " \u2014 ");

    private FeedRuleEngine() {
    }

    /** Hide_Posts_Group: true when the entry passes every enabled check. */
    public static boolean passesHidePostsGroup(FeedRules rules, RawEntry entry,
                                               Set<String> existingNormalizedDescriptions) {
        if (rules.isRequireImage() && !isHttpUrl(entry.imageUrl())) return false;
        if (rules.isRequireDescription() && isBlank(entry.summary())) return false;
        if (rules.isRequireDate() && entry.publishedAt() == null) return false;
        if (rules.isRequireSecureLink() && !startsWithIgnoreCase(trim(entry.link()), "https://")) return false;
        if (rules.isHideDuplicateDescriptions()) {
            String norm = normalizeDescription(entry.summary());
            if (!norm.isEmpty() && existingNormalizedDescriptions != null
                    && existingNormalizedDescriptions.contains(norm)) {
                return false;
            }
        }
        return true;
    }

    /** Whitelist and Blacklist, each matched only against its own Keyword_Fields. Exclude wins. */
    public static boolean passesKeywordLists(FeedRules rules, RawEntry entry) {
        List<String> include = sanitizeList(rules.getIncludeKeywords());
        if (!include.isEmpty() && !matchesAny(include, rules.getIncludeKeywordFields(), entry)) {
            return false;
        }
        List<String> exclude = sanitizeList(rules.getExcludeKeywords());
        return exclude.isEmpty() || !matchesAny(exclude, rules.getExcludeKeywordFields(), entry);
    }

    /**
     * Auto-clean the source name, then remove every Cleanup_Pattern, then trim. Repeats until
     * the title stops changing, so the result is stable under a second application.
     * Returns "" for a null title; the caller skips entries whose result is blank.
     */
    public static String cleanTitle(FeedRules rules, String sourceName, String title) {
        String current = title == null ? "" : title;
        List<String> patterns = sanitizeList(rules.getCleanupPatterns());
        while (true) {
            String next = current;
            if (rules.isAutoCleanSourceName()) {
                next = stripSourceName(next, sourceName);
            }
            for (String pattern : patterns) {
                next = removeAll(next, pattern);
            }
            next = next.trim();
            if (next.equals(current)) return next;
            current = next;
        }
    }

    /** Trims each entry, drops blank ones, keeps the original order. */
    public static List<String> sanitizeList(List<String> raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String s : raw) {
            if (s == null) continue;
            String t = s.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** Literal, case-insensitive substring test. A blank keyword never matches. */
    public static boolean containsKeyword(String haystack, String keyword) {
        if (haystack == null || isBlank(keyword)) return false;
        return indexOfIgnoreCase(haystack, keyword, 0) >= 0;
    }

    /** Lower-cased, whitespace runs collapsed to one space, trimmed. Null gives "". */
    public static String normalizeDescription(String summary) {
        if (summary == null) return "";
        StringBuilder sb = new StringBuilder(summary.length());
        boolean pendingSpace = false;
        for (int i = 0; i < summary.length(); i++) {
            char c = summary.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                pendingSpace = sb.length() > 0;
            } else {
                if (pendingSpace) sb.append(' ');
                pendingSpace = false;
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    // ---- helpers ----

    private static boolean matchesAny(List<String> keywords, Set<KeywordField> fields, RawEntry entry) {
        for (KeywordField field : fields) {
            String value = switch (field) {
                case TITLE -> entry.title();
                case DESCRIPTION -> entry.summary();
                case LINK -> entry.link();
                case IMAGE_URL -> entry.imageUrl();
            };
            for (String keyword : keywords) {
                if (containsKeyword(value, keyword)) return true;
            }
        }
        return false;
    }

    /** Removes a leading or trailing "Source + separator" segment, repeatedly. */
    private static String stripSourceName(String title, String sourceName) {
        String source = sourceName == null ? "" : sourceName.trim();
        if (source.isEmpty()) return title;
        String current = title;
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String sep : TITLE_SEPARATORS) {
                int segLen = source.length() + sep.length();
                if (current.length() >= segLen
                        && current.regionMatches(true, 0, source, 0, source.length())
                        && current.regionMatches(false, source.length(), sep, 0, sep.length())) {
                    current = current.substring(segLen);
                    changed = true;
                    break;
                }
                if (current.length() >= segLen) {
                    int start = current.length() - segLen;
                    if (current.regionMatches(false, start, sep, 0, sep.length())
                            && current.regionMatches(true, start + sep.length(), source, 0, source.length())) {
                        current = current.substring(0, start);
                        changed = true;
                        break;
                    }
                }
            }
        }
        return current;
    }

    /** Removes every non-overlapping occurrence of {@code pattern}, ignoring case, in one pass. */
    private static String removeAll(String text, String pattern) {
        if (isBlank(pattern)) return text;
        int idx = indexOfIgnoreCase(text, pattern, 0);
        if (idx < 0) return text;
        StringBuilder sb = new StringBuilder(text.length());
        int from = 0;
        while (idx >= 0) {
            sb.append(text, from, idx);
            from = idx + pattern.length();
            idx = indexOfIgnoreCase(text, pattern, from);
        }
        sb.append(text, from, text.length());
        return sb.toString();
    }

    private static int indexOfIgnoreCase(String text, String needle, int from) {
        int last = text.length() - needle.length();
        for (int i = Math.max(from, 0); i <= last; i++) {
            if (text.regionMatches(true, i, needle, 0, needle.length())) return i;
        }
        return -1;
    }

    private static boolean isHttpUrl(String url) {
        String t = trim(url);
        return (startsWithIgnoreCase(t, "http://") && t.length() > 7)
                || (startsWithIgnoreCase(t, "https://") && t.length() > 8);
    }

    private static boolean startsWithIgnoreCase(String s, String prefix) {
        return s.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
