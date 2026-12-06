package com.rss.service;

import java.util.List;
import java.util.Optional;

/**
 * Regions a visitor can be shown. Each regional topic belongs to exactly one region
 * (see {@link DefaultFeeds}); international topics belong to none and are shown to everyone.
 */
public final class Regions {

    /** key = value of the ?region= parameter; country = ISO 3166 code; language = ISO 639 code. */
    public record Region(String key, String label, String country, String language) {
    }

    public static final Region INTERNATIONAL = new Region("intl", "International", null, null);
    public static final Region LATVIA_LV = new Region("lv-lv", "Latvija (latviešu)", "LV", "lv");
    public static final Region LATVIA_RU = new Region("lv-ru", "Латвия (по-русски)", "LV", "ru");
    public static final Region RUSSIA = new Region("ru", "Россия", "RU", "ru");

    public static final List<Region> ALL = List.of(INTERNATIONAL, LATVIA_LV, LATVIA_RU, RUSSIA);

    private Regions() {
    }

    public static Optional<Region> byKey(String key) {
        if (key == null) return Optional.empty();
        return ALL.stream().filter(r -> r.key().equalsIgnoreCase(key.trim())).findFirst();
    }

    /** Picks the region for a country and the browser's preferred language. */
    public static Region forCountry(String country, String language) {
        if ("LV".equalsIgnoreCase(country)) {
            return "ru".equalsIgnoreCase(language) ? LATVIA_RU : LATVIA_LV;
        }
        if ("RU".equalsIgnoreCase(country)) {
            return RUSSIA;
        }
        return INTERNATIONAL;
    }
}
