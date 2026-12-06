package com.rss.feed;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;

/** Pure helpers for comparing article titles across sources. */
public final class TitleSimilarity {

    private static final int MIN_WORD_LENGTH = 3;
    private static final int MIN_WORDS_FOR_SIMILARITY = 3;

    /** Short list of articles, conjunctions and prepositions (English, Latvian, Russian). */
    private static final Set<String> STOP_WORDS = Set.of(
            // English
            "the", "and", "for", "with", "from", "that", "this", "are", "was", "were", "has", "have",
            "had", "its", "not", "but", "into", "over", "after", "about", "will", "who", "how", "what",
            // Latvian
            "un", "ar", "par", "uz", "no", "ka", "kas", "vai", "bet", "pie", "pēc", "kā", "tas", "tā",
            "ir", "bija", "arī", "līdz", "pret", "caur", "starp",
            // Russian
            "и", "в", "во", "на", "с", "со", "по", "за", "из", "от", "до", "для", "что", "как", "это",
            "при", "про", "над", "под", "или", "но", "не", "об", "о", "к", "у");

    private TitleSimilarity() {}

    /**
     * Normalized form of a title: lower-case, non-letter/digit runs replaced by one space,
     * stop words and words shorter than 3 characters removed, words joined by single spaces.
     */
    public static String titleKey(String title) {
        if (title == null) return "";
        String lower = title.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); ) {
            int cp = lower.codePointAt(i);
            sb.appendCodePoint(Character.isLetterOrDigit(cp) ? cp : ' ');
            i += Character.charCount(cp);
        }
        StringJoiner out = new StringJoiner(" ");
        for (String w : sb.toString().split(" ")) {
            if (w.codePointCount(0, w.length()) < MIN_WORD_LENGTH) continue; // also skips empties
            if (STOP_WORDS.contains(w)) continue;
            out.add(w);
        }
        return out.toString();
    }

    /**
     * Two keys are near duplicates when the Jaccard similarity of their word sets is at least
     * {@code threshold}. If either key has fewer than 3 words, only identical keys match.
     */
    public static boolean isNearDuplicate(String keyA, String keyB, double threshold) {
        if (keyA == null || keyB == null) return false;
        if (wordCount(keyA) < MIN_WORDS_FOR_SIMILARITY || wordCount(keyB) < MIN_WORDS_FOR_SIMILARITY) {
            return keyA.equals(keyB);
        }
        Set<String> a = new HashSet<>(Arrays.asList(keyA.split(" ")));
        Set<String> b = new HashSet<>(Arrays.asList(keyB.split(" ")));
        Set<String> inter = new HashSet<>(a);
        inter.retainAll(b);
        int union = a.size() + b.size() - inter.size();
        return union > 0 && (double) inter.size() / union >= threshold;
    }

    private static int wordCount(String key) {
        return key.isEmpty() ? 0 : key.split(" ").length;
    }
}
