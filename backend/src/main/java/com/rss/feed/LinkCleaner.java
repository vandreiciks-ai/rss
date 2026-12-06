package com.rss.feed;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Removes tracking query parameters (utm_*, at_medium, at_campaign, fbclid, gclid) from links.
 * Works on the raw string so everything else (scheme, host, path, fragment, remaining
 * parameters and their encoding) is preserved exactly.
 */
public final class LinkCleaner {

    private LinkCleaner() {
    }

    public static String stripTrackingParams(String link) {
        if (link == null || link.isEmpty()) {
            return link;
        }
        try {
            new URI(link);
        } catch (URISyntaxException | IllegalArgumentException e) {
            return link;
        }
        int hash = link.indexOf('#');
        String fragment = hash >= 0 ? link.substring(hash) : "";
        String beforeFragment = hash >= 0 ? link.substring(0, hash) : link;
        int q = beforeFragment.indexOf('?');
        if (q < 0) {
            return link;
        }
        String base = beforeFragment.substring(0, q);
        String query = beforeFragment.substring(q + 1);

        List<String> kept = new ArrayList<>();
        boolean removed = false;
        for (String pair : query.split("&", -1)) {
            if (isTracking(pair)) {
                removed = true;
            } else {
                kept.add(pair);
            }
        }
        if (!removed) {
            return link;
        }
        String rest = String.join("&", kept);
        return rest.isEmpty() ? base + fragment : base + "?" + rest + fragment;
    }

    private static boolean isTracking(String pair) {
        int eq = pair.indexOf('=');
        String name = (eq >= 0 ? pair.substring(0, eq) : pair).toLowerCase(Locale.ROOT);
        return name.startsWith("utm_")
                || name.equals("at_medium")
                || name.equals("at_campaign")
                || name.equals("fbclid")
                || name.equals("gclid");
    }
}
