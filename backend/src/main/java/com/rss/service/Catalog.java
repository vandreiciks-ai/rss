package com.rss.service;

import java.util.ArrayList;
import java.util.List;

/**
 * Curated catalog of well-known sources shown on the landing page. Pure compiled-in data,
 * analogous to {@link DefaultFeeds}.
 *
 * <p>Entries marked "from DefaultFeeds" reuse a URL (and title) from {@link DefaultFeeds#FEEDS}, which are
 * already checked to parse. Entries built with {@code n(...)} are NEW and not covered by that check.
 *
 * <p>IMPORTANT (requirement 7.8): every URL here must be verified to load as a real RSS/Atom feed
 * before release. Re-verify the {@code n(...)} entries first.
 */
public final class Catalog {

    /**
     * helperKind is null for normal sources; "youtube" for the YouTube helper card
     * (feedUrl is null for it).
     */
    public record Entry(String name, List<String> categories, String feedUrl, String siteDomain,
                        String helperKind) {}

    public static final List<String> CATEGORIES = List.of(
            "News", "Business", "Technology", "Science", "Sports", "Entertainment", "Music", "Gaming",
            "Finance", "Health", "Travel", "Politics", "Lifestyle", "Beauty", "Latvia", "Russian-language");

    public static final List<Entry> ENTRIES = buildEntries();

    private static List<Entry> buildEntries() {
        List<Entry> e = new ArrayList<>();

        // Helper card (shown in every category). No Reddit card: Reddit no longer offers RSS.
        // No keyword card: keyword search is not available.
        e.add(new Entry("YouTube channel", CATEGORIES, null, "youtube.com", "youtube"));

        // News
        e.add(d("https://feeds.bbci.co.uk/news/world/rss.xml", "bbc.co.uk", "News"));
        e.add(d("https://www.theguardian.com/world/rss", "theguardian.com", "News"));
        e.add(d("https://feeds.npr.org/1001/rss.xml", "npr.org", "News"));
        e.add(d("https://rss.nytimes.com/services/xml/rss/nyt/World.xml", "nytimes.com", "News"));
        e.add(d("https://feeds.nbcnews.com/nbcnews/public/news", "nbcnews.com", "News"));
        e.add(d("https://abcnews.go.com/abcnews/internationalheadlines", "abcnews.go.com", "News"));
        e.add(d("https://api.axios.com/feed/", "axios.com", "News"));
        e.add(d("https://moxie.foxnews.com/google-publisher/us.xml", "foxnews.com", "News"));

        // Politics
        e.add(d("https://thehill.com/feed/", "thehill.com", "Politics"));
        e.add(d("https://rss.politico.com/politics-news.xml", "politico.com", "Politics"));
        e.add(d("https://feeds.npr.org/1014/rss.xml", "npr.org", "Politics"));
        e.add(d("https://www.theguardian.com/us-news/us-politics/rss", "theguardian.com", "Politics"));

        // Business / Finance
        e.add(d("https://feeds.bbci.co.uk/news/business/rss.xml", "bbc.co.uk", "Business", "Finance"));
        e.add(d("https://fortune.com/feed/", "fortune.com", "Business", "Finance"));
        e.add(d("https://www.forbes.com/business/feed/", "forbes.com", "Business"));
        e.add(d("https://feeds.businessinsider.com/custom/all", "businessinsider.com", "Business", "Finance"));
        e.add(d("https://rss.nytimes.com/services/xml/rss/nyt/Business.xml", "nytimes.com", "Business"));
        e.add(n("CNBC", "https://www.cnbc.com/id/100003114/device/rss/rss.html", "cnbc.com",
                "Business", "Finance"));
        e.add(n("Yahoo Finance", "https://finance.yahoo.com/news/rssindex", "finance.yahoo.com", "Finance"));

        // Technology
        e.add(d("https://feeds.arstechnica.com/arstechnica/index", "arstechnica.com", "Technology"));
        e.add(d("https://www.theverge.com/rss/index.xml", "theverge.com", "Technology"));
        e.add(d("https://www.wired.com/feed/rss", "wired.com", "Technology"));
        e.add(d("https://www.engadget.com/rss.xml", "engadget.com", "Technology"));
        e.add(d("https://www.cnet.com/rss/news/", "cnet.com", "Technology"));
        e.add(n("Hacker News", "https://news.ycombinator.com/rss", "news.ycombinator.com", "Technology"));

        // Science
        e.add(d("https://www.nasa.gov/rss/dyn/breaking_news.rss", "nasa.gov", "Science"));
        e.add(d("https://www.livescience.com/feeds/all", "livescience.com", "Science"));
        e.add(d("https://www.newscientist.com/feed/home/", "newscientist.com", "Science"));
        e.add(d("https://www.popsci.com/feed/", "popsci.com", "Science"));
        e.add(d("https://www.smithsonianmag.com/rss/latest_articles/", "smithsonianmag.com", "Science"));

        // Sports
        e.add(d("https://feeds.bbci.co.uk/sport/rss.xml", "bbc.co.uk", "Sports"));
        e.add(d("https://www.theguardian.com/sport/rss", "theguardian.com", "Sports"));
        e.add(d("https://www.cbssports.com/rss/headlines/", "cbssports.com", "Sports"));
        e.add(d("https://sports.yahoo.com/rss/", "sports.yahoo.com", "Sports"));

        // Entertainment
        e.add(d("https://variety.com/feed/", "variety.com", "Entertainment"));
        e.add(d("https://deadline.com/feed/", "deadline.com", "Entertainment"));
        e.add(d("https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml", "bbc.co.uk", "Entertainment"));
        e.add(d("https://collider.com/feed/", "collider.com", "Entertainment"));
        e.add(d("https://screenrant.com/feed/", "screenrant.com", "Entertainment"));

        // Music
        e.add(d("https://www.rollingstone.com/music/feed/", "rollingstone.com", "Music"));
        e.add(d("https://www.billboard.com/feed/", "billboard.com", "Music"));
        e.add(d("https://pitchfork.com/feed/feed-news/rss", "pitchfork.com", "Music"));
        e.add(d("https://www.nme.com/feed", "nme.com", "Music"));

        // Gaming
        e.add(d("https://www.polygon.com/rss/index.xml", "polygon.com", "Gaming"));
        e.add(d("https://kotaku.com/rss", "kotaku.com", "Gaming"));
        e.add(d("https://feeds.feedburner.com/ign/all", "ign.com", "Gaming"));
        e.add(d("https://www.gamespot.com/feeds/mashup/", "gamespot.com", "Gaming"));

        // Health
        e.add(d("https://feeds.bbci.co.uk/news/health/rss.xml", "bbc.co.uk", "Health"));
        e.add(d("https://feeds.npr.org/1128/rss.xml", "npr.org", "Health"));
        e.add(d("https://www.statnews.com/feed/", "statnews.com", "Health"));
        e.add(d("https://rss.nytimes.com/services/xml/rss/nyt/Health.xml", "nytimes.com", "Health"));

        // Travel
        e.add(d("https://www.theguardian.com/travel/rss", "theguardian.com", "Travel"));
        e.add(d("https://www.cntraveler.com/feed/rss", "cntraveler.com", "Travel"));
        e.add(d("https://thepointsguy.com/feed/", "thepointsguy.com", "Travel"));

        // Lifestyle
        e.add(d("https://www.bonappetit.com/feed/rss", "bonappetit.com", "Lifestyle"));
        e.add(d("https://www.eater.com/rss/index.xml", "eater.com", "Lifestyle"));
        e.add(d("https://www.vogue.com/feed/rss", "vogue.com", "Lifestyle", "Beauty"));
        e.add(d("https://www.gq.com/feed/rss", "gq.com", "Lifestyle"));
        e.add(d("https://www.theatlantic.com/feed/all/", "theatlantic.com", "Lifestyle"));

        // Beauty (n(...) feed URLs verified to return valid RSS on 2026-11-29).
        // Vogue is already listed under Lifestyle above (from DefaultFeeds) and also carries "Beauty".
        e.add(n("Allure", "https://www.allure.com/feed/rss", "allure.com", "Beauty"));
        e.add(n("Refinery29 Beauty", "https://www.refinery29.com/en-us/beauty/rss.xml", "refinery29.com",
                "Beauty"));
        e.add(n("Harper's BAZAAR Beauty", "https://www.harpersbazaar.com/rss/beauty.xml/",
                "harpersbazaar.com", "Beauty"));
        e.add(n("NewBeauty", "https://www.newbeauty.com/feed/", "newbeauty.com", "Beauty"));
        e.add(n("Stylecraze", "https://www.stylecraze.com/feed/", "stylecraze.com", "Beauty", "Lifestyle"));
        e.add(n("StyleCaster", "https://stylecaster.com/feed/", "stylecaster.com", "Beauty", "Lifestyle"));
        e.add(n("WWD Beauty", "https://wwd.com/beauty-industry-news/feed/", "wwd.com", "Beauty", "Business"));
        e.add(n("Essence", "https://www.essence.com/feed/", "essence.com", "Beauty", "Lifestyle"));
        e.add(n("Fashionista", "https://fashionista.com/.rss/full/", "fashionista.com", "Beauty",
                "Lifestyle"));
        // Checked 2026-11-29 and not added (no working public feed): Into The Gloss, PureWow, Byrdie, Shape, Health.com, Dazed Beauty, CR Fashion Book, LIVESTRONG, NaturallyCurly, Her Beauty.
        e.add(n("Bustle", "https://www.bustle.com/rss", "bustle.com", "Beauty", "Lifestyle"));
        e.add(n("The Right Hairstyles", "https://www.therighthairstyles.com/feed/", "therighthairstyles.com",
                "Beauty"));
        e.add(n("The Skincare Edit", "https://theskincareedit.com/feed", "theskincareedit.com", "Beauty"));
        e.add(n("Prima", "https://www.prima.co.uk/rss/all.xml/", "prima.co.uk", "Beauty", "Lifestyle"));
        e.add(n("The Trend Spotter", "https://www.thetrendspotter.net/feed/", "thetrendspotter.net", "Beauty",
                "Lifestyle"));
        e.add(n("The Zoe Report", "https://www.thezoereport.com/rss", "thezoereport.com", "Beauty",
                "Lifestyle"));
        e.add(n("The Business of Fashion", "https://www.businessoffashion.com/arc/outboundfeeds/rss/",
                "businessoffashion.com", "Beauty", "Business"));
        e.add(n("Stylist", "https://www.stylist.co.uk/feed", "stylist.co.uk", "Beauty", "Lifestyle"));
        e.add(n("mindbodygreen", "https://www.mindbodygreen.com/rss.xml", "mindbodygreen.com", "Beauty",
                "Health"));

        // Latvia
        e.add(d("https://www.delfi.lv/rss.xml", "delfi.lv", "Latvia", "News"));
        e.add(d("https://www.tvnet.lv/rss", "tvnet.lv", "Latvia", "News"));
        e.add(d("https://www.lsm.lv/rss/?catid=20", "lsm.lv", "Latvia", "News"));
        e.add(d("https://sportacentrs.com/static/non-publish/rss/sc/rss.xml", "sportacentrs.com",
                "Latvia", "Sports"));

        // Russian-language
        e.add(d("https://rus.delfi.lv/rss.xml", "rus.delfi.lv", "Russian-language", "Latvia"));
        e.add(d("https://rus.lsm.lv/rss/", "rus.lsm.lv", "Russian-language", "Latvia"));
        e.add(d("https://meduza.io/rss/all", "meduza.io", "Russian-language", "News"));
        e.add(d("https://feeds.bbci.co.uk/russian/rss.xml", "bbc.com", "Russian-language", "News"));
        e.add(d("https://rssexport.rbc.ru/rbcnews/news/30/full.rss", "rbc.ru", "Russian-language", "News"));
        e.add(d("https://www.kommersant.ru/RSS/news.xml", "kommersant.ru", "Russian-language", "News"));

        return List.copyOf(e);
    }

    /** Entry from {@link DefaultFeeds}: name comes from the default feed's title. Fails fast if absent. */
    private static Entry d(String url, String domain, String... categories) {
        String title = DefaultFeeds.FEEDS.stream()
                .filter(s -> s.url().equals(url))
                .map(DefaultFeeds.Seed::title)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Not in DefaultFeeds: " + url));
        return new Entry(title, List.of(categories), url, domain, null);
    }

    /** NEW entry, not in DefaultFeeds. Must be verified to load as a feed before release (req. 7.8). */
    private static Entry n(String name, String url, String domain, String... categories) {
        return new Entry(name, List.of(categories), url, domain, null);
    }

    private Catalog() {
    }
}
