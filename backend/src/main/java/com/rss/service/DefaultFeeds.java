package com.rss.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Built-in feeds, grouped by topic. The order of this list is also the order the topics
 * appear on the page. Every feed here was checked to parse and to include article images.
 */
public final class DefaultFeeds {

    /** region = null for international feeds, otherwise a {@link Regions.Region} key. */
    public record Seed(String url, String title, String topic, String region,
                       com.rss.entity.FeedRules initialRules) {
        Seed(String url, String title, String topic, String region) {
            this(url, title, topic, region, null);
        }

        Seed(String url, String title, String topic) {
            this(url, title, topic, null, null);
        }
    }

    private static Seed lv(String url, String title, String topic) {
        return new Seed(url, title, topic, Regions.LATVIA_LV.key());
    }

    private static Seed lvRu(String url, String title, String topic) {
        return new Seed(url, title, topic, Regions.LATVIA_RU.key());
    }

    private static Seed ru(String url, String title, String topic) {
        return new Seed(url, title, topic, Regions.RUSSIA.key());
    }

    /**
     * Country sections, shown only to visitors of that region (or who pick it in the Region menu).
     * Topic names are in the region's language and prefixed with the country so they never clash with
     * international topics. Source names differ per language ("Delfi" vs "Delfi RU") so source pages
     * don't mix languages. Order here = order on the page.
     */
    public static final List<Seed> REGIONAL = List.of(
            // ---- Latvia, Latvian language
            lv("https://www.delfi.lv/rss.xml", "Delfi", "Latvija: Ziņas"),
            lv("https://www.tvnet.lv/rss", "TVNET", "Latvija: Ziņas"),
            lv("https://www.lsm.lv/rss/?catid=20", "LSM", "Latvija: Ziņas"),
            lv("https://www.lsm.lv/rss/?catid=21", "LSM", "Latvija: Pasaulē"),
            lv("https://www.lsm.lv/rss/?catid=22", "LSM", "Latvija: Ekonomika"),
            lv("https://www.lsm.lv/rss/?catid=15", "LSM", "Latvija: Sports"),
            lv("https://sportacentrs.com/static/non-publish/rss/sc/rss.xml", "Sportacentrs.com", "Latvija: Sports"),
            lv("https://www.lsm.lv/rss/?catid=67", "LSM", "Latvija: Kultūra"),
            lv("https://www.lsm.lv/rss/?catid=23", "LSM", "Latvija: Izklaide"),
            lv("https://www.lsm.lv/rss/?catid=51", "LSM", "Latvija: Veselība"),
            lv("https://www.lsm.lv/rss/?catid=61", "LSM", "Latvija: Tehnoloģijas un zinātne"),
            // ---- Latvia, Russian language
            lvRu("https://rus.delfi.lv/rss.xml", "Delfi RU", "Латвия: Новости"),
            lvRu("https://rus.tvnet.lv/rss", "TVNET RU", "Латвия: Новости"),
            lvRu("https://rus.lsm.lv/rss/", "LSM RU", "Латвия: Новости"),
            // ---- Russia: independent outlets first, then outlets based in Russia
            ru("https://meduza.io/rss/all", "Meduza", "Россия: Независимые СМИ"),
            ru("https://feeds.bbci.co.uk/russian/rss.xml", "BBC Русская служба", "Россия: Независимые СМИ"),
            ru("https://theins.ru/feed", "The Insider", "Россия: Независимые СМИ"),
            ru("https://novayagazeta.eu/feed/rss", "Новая газета Европа", "Россия: Независимые СМИ"),
            ru("https://rssexport.rbc.ru/rbcnews/news/30/full.rss", "РБК", "Россия: Новости"),
            ru("https://www.gazeta.ru/export/rss/first.xml", "Газета.Ru", "Россия: Новости"),
            ru("https://www.kommersant.ru/RSS/news.xml", "Коммерсантъ", "Россия: Новости"));

    public static final List<Seed> INTERNATIONAL = List.of(
            // World
            new Seed("https://feeds.bbci.co.uk/news/world/rss.xml", "BBC News", "World"),
            new Seed("https://www.theguardian.com/world/rss", "The Guardian", "World"),
            new Seed("https://feeds.npr.org/1004/rss.xml", "NPR", "World"),
            new Seed("https://rss.nytimes.com/services/xml/rss/nyt/World.xml", "The New York Times", "World"),
            new Seed("https://feeds.nbcnews.com/nbcnews/public/world", "NBC News", "World"),
            new Seed("https://abcnews.go.com/abcnews/internationalheadlines", "ABC News", "World"),
            // Axios has no world-only feed; this is its top stories feed
            new Seed("https://api.axios.com/feed/", "Axios", "World"),
            // US News
            new Seed("https://feeds.npr.org/1001/rss.xml", "NPR", "US News"),
            new Seed("https://www.theguardian.com/us-news/rss", "The Guardian", "US News"),
            new Seed("https://rss.nytimes.com/services/xml/rss/nyt/US.xml", "The New York Times", "US News"),
            new Seed("https://feeds.nbcnews.com/nbcnews/public/news", "NBC News", "US News"),
            new Seed("https://abcnews.go.com/abcnews/usheadlines", "ABC News", "US News"),
            new Seed("https://moxie.foxnews.com/google-publisher/us.xml", "Fox News", "US News"),
            // Politics
            new Seed("https://feeds.npr.org/1014/rss.xml", "NPR", "Politics"),
            new Seed("https://www.theguardian.com/us-news/us-politics/rss", "The Guardian", "Politics"),
            new Seed("https://thehill.com/feed/", "The Hill", "Politics"),
            new Seed("https://rss.nytimes.com/services/xml/rss/nyt/Politics.xml", "The New York Times", "Politics"),
            new Seed("https://rss.politico.com/politics-news.xml", "Politico", "Politics"),
            new Seed("https://moxie.foxnews.com/google-publisher/politics.xml", "Fox News", "Politics"),
            new Seed("https://feeds.nbcnews.com/nbcnews/public/politics", "NBC News", "Politics"),
            new Seed("https://abcnews.go.com/abcnews/politicsheadlines", "ABC News", "Politics"),
            // Business
            new Seed("https://feeds.bbci.co.uk/news/business/rss.xml", "BBC News", "Business"),
            new Seed("https://www.theguardian.com/uk/business/rss", "The Guardian", "Business"),
            new Seed("https://fortune.com/feed/", "Fortune", "Business"),
            new Seed("https://rss.nytimes.com/services/xml/rss/nyt/Business.xml", "The New York Times", "Business"),
            new Seed("https://www.forbes.com/business/feed/", "Forbes", "Business"),
            new Seed("https://feeds.businessinsider.com/custom/all", "Business Insider", "Business"),
            // Technology
            new Seed("https://feeds.arstechnica.com/arstechnica/index", "Ars Technica", "Technology"),
            new Seed("https://www.theverge.com/rss/index.xml", "The Verge", "Technology"),
            new Seed("https://www.wired.com/feed/rss", "WIRED", "Technology"),
            new Seed("https://www.engadget.com/rss.xml", "Engadget", "Technology"),
            new Seed("https://www.cnet.com/rss/news/", "CNET", "Technology"),
            // Science
            new Seed("https://www.nasa.gov/rss/dyn/breaking_news.rss", "NASA", "Science"),
            new Seed("https://www.livescience.com/feeds/all", "Live Science", "Science"),
            new Seed("https://www.newscientist.com/feed/home/", "New Scientist", "Science"),
            new Seed("https://feeds.bbci.co.uk/news/science_and_environment/rss.xml", "BBC News", "Science"),
            new Seed("https://rss.nytimes.com/services/xml/rss/nyt/Science.xml", "The New York Times", "Science"),
            new Seed("https://www.popsci.com/feed/", "Popular Science", "Science"),
            new Seed("https://www.smithsonianmag.com/rss/latest_articles/", "Smithsonian", "Science"),
            // Health
            new Seed("https://feeds.bbci.co.uk/news/health/rss.xml", "BBC News", "Health"),
            new Seed("https://feeds.npr.org/1128/rss.xml", "NPR", "Health"),
            new Seed("https://rss.nytimes.com/services/xml/rss/nyt/Health.xml", "The New York Times", "Health"),
            new Seed("https://www.statnews.com/feed/", "STAT", "Health"),
            new Seed("https://feeds.nbcnews.com/nbcnews/public/health", "NBC News", "Health"),
            new Seed("https://abcnews.go.com/abcnews/healthheadlines", "ABC News", "Health"),
            new Seed("https://moxie.foxnews.com/google-publisher/health.xml", "Fox News", "Health"),
            // Environment
            new Seed("https://www.theguardian.com/environment/rss", "The Guardian", "Environment"),
            new Seed("https://rss.nytimes.com/services/xml/rss/nyt/Climate.xml", "The New York Times", "Environment"),
            new Seed("https://grist.org/feed/", "Grist", "Environment"),
            // Sports
            new Seed("https://feeds.bbci.co.uk/sport/rss.xml", "BBC Sport", "Sports"),
            new Seed("https://www.theguardian.com/sport/rss", "The Guardian", "Sports"),
            new Seed("https://www.cbssports.com/rss/headlines/", "CBS Sports", "Sports"),
            new Seed("https://sports.yahoo.com/rss/", "Yahoo Sports", "Sports"),
            // Entertainment
            new Seed("https://variety.com/feed/", "Variety", "Entertainment"),
            new Seed("https://deadline.com/feed/", "Deadline", "Entertainment"),
            new Seed("https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml", "BBC News", "Entertainment"),
            new Seed("https://www.eonline.com/syndication/feeds/rssfeeds/topstories.xml", "E! News", "Entertainment"),
            // Music
            new Seed("https://www.rollingstone.com/music/feed/", "Rolling Stone", "Music"),
            new Seed("https://www.billboard.com/feed/", "Billboard", "Music"),
            new Seed("https://pitchfork.com/feed/feed-news/rss", "Pitchfork", "Music"),
            new Seed("https://www.nme.com/feed", "NME", "Music"),
            new Seed("https://www.stereogum.com/feed/", "Stereogum", "Music"),
            // Movies
            // Named without "/" so the source page URL works (Tomcat rejects %2F in paths)
            new Seed("https://www.slashfilm.com/feed/", "SlashFilm", "Movies"),
            new Seed("https://www.theguardian.com/film/rss", "The Guardian", "Movies"),
            new Seed("https://collider.com/feed/", "Collider", "Movies"),
            new Seed("https://screenrant.com/feed/", "Screen Rant", "Movies"),
            // TV
            new Seed("https://tvline.com/feed/", "TVLine", "TV"),
            new Seed("https://www.theguardian.com/tv-and-radio/rss", "The Guardian", "TV"),
            // Gaming
            new Seed("https://www.polygon.com/rss/index.xml", "Polygon", "Gaming"),
            new Seed("https://kotaku.com/rss", "Kotaku", "Gaming"),
            new Seed("https://feeds.feedburner.com/ign/all", "IGN", "Gaming"),
            new Seed("https://www.gamespot.com/feeds/mashup/", "GameSpot", "Gaming"),
            // Food
            new Seed("https://www.bonappetit.com/feed/rss", "Bon Appétit", "Food"),
            new Seed("https://www.theguardian.com/food/rss", "The Guardian", "Food"),
            new Seed("https://www.eater.com/rss/index.xml", "Eater", "Food"),
            // Travel
            new Seed("https://www.theguardian.com/travel/rss", "The Guardian", "Travel"),
            new Seed("https://www.cntraveler.com/feed/rss", "Condé Nast Traveler", "Travel"),
            new Seed("https://thepointsguy.com/feed/", "The Points Guy", "Travel"),
            // Style
            new Seed("https://www.vogue.com/feed/rss", "Vogue", "Style"),
            new Seed("https://www.gq.com/feed/rss", "GQ", "Style"),
            new Seed("https://www.harpersbazaar.com/rss/all.xml/", "Harper's Bazaar", "Style"),
            new Seed("https://www.elle.com/rss/all.xml/", "ELLE", "Style"),
            // Autos
            new Seed("https://www.caranddriver.com/rss/all.xml/", "Car and Driver", "Autos"),
            new Seed("https://www.motor1.com/rss/news/all/", "Motor1", "Autos"),
            new Seed("https://jalopnik.com/rss", "Jalopnik", "Autos"),
            // Perspectives (opinion and analysis)
            new Seed("https://www.theatlantic.com/feed/all/", "The Atlantic", "Perspectives"),
            new Seed("https://www.theguardian.com/commentisfree/rss", "The Guardian", "Perspectives"),
            new Seed("https://theconversation.com/us/articles.atom", "The Conversation", "Perspectives"),
            new Seed("https://rss.nytimes.com/services/xml/rss/nyt/Opinion.xml", "The New York Times", "Perspectives"),
            new Seed("https://www.newyorker.com/feed/everything", "The New Yorker", "Perspectives"));

    /**
     * Former default feeds, removed at startup (or kept privately if visitors follow them).
     * The general LSM feed was replaced by LSM's category feeds (?catid=...).
     */
    public static final Set<String> RETIRED_URLS = Set.of("https://www.lsm.lv/rss/");

    /** Every built-in feed: regional first, then international. */
    public static final List<Seed> FEEDS = Stream.concat(REGIONAL.stream(), INTERNATIONAL.stream()).toList();

    /** Topics in display order. */
    public static final List<String> TOPIC_ORDER =
            List.copyOf(new LinkedHashSet<>(FEEDS.stream().map(Seed::topic).toList()));

    public static final Set<String> URLS = Set.copyOf(FEEDS.stream().map(Seed::url).toList());

    /** Regional topic -> region key. Topics not in this map are international. */
    public static final Map<String, String> TOPIC_REGION = REGIONAL.stream()
            .collect(Collectors.toUnmodifiableMap(Seed::topic, Seed::region, (a, b) -> a));

    public static Optional<String> regionOf(String topic) {
        return Optional.ofNullable(TOPIC_REGION.get(topic));
    }

    private DefaultFeeds() {
    }
}
