package com.rss.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keyword topics: feed-less topics made of the articles of other ("source") topics that
 * match at least one keyword in title or summary. Defined in code, next to {@link DefaultFeeds}.
 */
public final class KeywordTopics {

    private static final Logger log = LoggerFactory.getLogger(KeywordTopics.class);

    /** region = {@link Regions.Region#key()}; sourceTopics are {@link DefaultFeeds} topic names. */
    public record Definition(String name, List<String> sourceTopics, List<String> keywords, String region) {
    }

    public static final List<Definition> ALL = List.of(
            new Definition("Hockey", List.of("Latvija: Sports"),
                    List.of("hokej", "hockey", "хокке"), Regions.LATVIA_LV.key())
    );

    private KeywordTopics() {
    }

    /**
     * Startup validation. Throws IllegalStateException naming a definition whose name equals an
     * existing feed topic. Source topics missing from {@code existingTopics} are logged and dropped
     * from the returned (effective) definitions.
     */
    public static List<Definition> validate(List<Definition> definitions, Collection<String> existingTopics) {
        List<Definition> effective = new ArrayList<>();
        for (Definition d : definitions) {
            if (existingTopics.contains(d.name())) {
                throw new IllegalStateException("Keyword topic '" + d.name()
                        + "' has the same name as an existing feed topic");
            }
            List<String> sources = new ArrayList<>();
            for (String s : d.sourceTopics()) {
                if (existingTopics.contains(s)) {
                    sources.add(s);
                } else {
                    log.warn("Keyword topic '{}': source topic '{}' does not exist, ignoring it", d.name(), s);
                }
            }
            effective.add(new Definition(d.name(), List.copyOf(sources), d.keywords(), d.region()));
        }
        return List.copyOf(effective);
    }
}
