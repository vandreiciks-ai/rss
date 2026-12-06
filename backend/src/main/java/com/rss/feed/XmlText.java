package com.rss.feed;

/** Pure helpers for emitting text into XML 1.0 documents. */
public final class XmlText {

    private XmlText() {
    }

    /**
     * Returns {@code s} with characters not allowed by XML 1.0 removed (including unpaired
     * surrogates) and {@code & < > " '} replaced by their predefined entities.
     * Returns an empty string for null.
     */
    public static String escape(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length() + 16);
        int i = 0;
        int n = s.length();
        while (i < n) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            // codePointAt returns a lone surrogate as-is; it falls in the disallowed range below.
            if (!isAllowed(cp)) {
                continue;
            }
            switch (cp) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&apos;");
                default -> out.appendCodePoint(cp);
            }
        }
        return out.toString();
    }

    private static boolean isAllowed(int cp) {
        return cp == 0x9 || cp == 0xA || cp == 0xD
                || (cp >= 0x20 && cp <= 0xD7FF)
                || (cp >= 0xE000 && cp <= 0xFFFD)
                || (cp >= 0x10000 && cp <= 0x10FFFF);
    }
}
