package com.rss.feed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rss.feed.model.FeedModels.Author;
import com.rss.feed.model.FeedModels.Content;
import com.rss.feed.model.FeedModels.Details;
import com.rss.feed.model.FeedModels.FeedEntry;
import com.rss.feed.model.FeedModels.FeedInfo;
import com.rss.feed.model.FeedModels.Image;
import com.rss.feed.model.FeedModels.ParsedFeed;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parses RSS (0.9x, 1.0, 2.0), ATOM and JSON Feed documents into the unified API model.
 * Uses the JDK XML parser with external entities and DTD loading disabled (XXE safe).
 */
@Component
public class FeedParser {

    private static final String NS_ATOM = "http://www.w3.org/2005/Atom";
    private static final String NS_RSS1 = "http://purl.org/rss/1.0/";
    private static final String NS_CONTENT = "http://purl.org/rss/1.0/modules/content/";
    private static final String NS_DC = "http://purl.org/dc/elements/1.1/";
    private static final Set<String> NS_MEDIA = Set.of("http://search.yahoo.com/mrss/", "http://search.yahoo.com/mrss");
    private static final Set<String> EXTENSION_NS = Set.of(NS_ATOM, NS_CONTENT, NS_DC,
            "http://search.yahoo.com/mrss/", "http://search.yahoo.com/mrss");

    /** Same format as the docs, e.g. "Mon, 31 Jan 2022 20:46:00 +0000". */
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).withZone(ZoneOffset.UTC);
    private static final Pattern IMAGE_EXT = Pattern.compile("(?i).*\\.(jpe?g|png|gif|webp|avif)$");
    private static final Map<String, String> ZONES = Map.ofEntries(
            Map.entry("UT", "GMT"), Map.entry("UTC", "GMT"), Map.entry("Z", "GMT"),
            Map.entry("EST", "-0500"), Map.entry("EDT", "-0400"), Map.entry("CST", "-0600"),
            Map.entry("CDT", "-0500"), Map.entry("MST", "-0700"), Map.entry("MDT", "-0600"),
            Map.entry("PST", "-0800"), Map.entry("PDT", "-0700"), Map.entry("CET", "+0100"),
            Map.entry("CEST", "+0200"), Map.entry("BST", "+0100"), Map.entry("IST", "+0530"));

    private final ObjectMapper mapper;
    private final DocumentBuilderFactory factory;

    public FeedParser(ObjectMapper mapper) {
        this.mapper = mapper;
        this.factory = secureFactory();
    }

    public ParsedFeed parse(byte[] body, String feedUrl) {
        if (body == null || body.length == 0) {
            throw new FeedException("Invalid Feed: empty response");
        }
        return looksLikeJson(body) ? parseJsonFeed(body, feedUrl) : parseXml(body, feedUrl);
    }

    // =================================================================== XML

    private ParsedFeed parseXml(byte[] body, String feedUrl) {
        Document doc;
        try {
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler()); // silent warnings, throws on fatal errors
            doc = builder.parse(new ByteArrayInputStream(body));
        } catch (Exception e) {
            throw new FeedException("Invalid Feed URL", e);
        }
        Element root = doc.getDocumentElement();
        String name = localName(root);

        if ("feed".equals(name) && NS_ATOM.equals(root.getNamespaceURI())) {
            return parseAtom(root, feedUrl);
        }
        if ("rss".equals(name)) {
            Element channel = child(root, "channel");
            if (channel == null) throw new FeedException("Invalid Feed URL");
            return parseRss(channel, children(channel, "item"), feedUrl);
        }
        if ("RDF".equals(name)) { // RSS 1.0: items are siblings of <channel>
            Element channel = child(root, "channel");
            if (channel == null) throw new FeedException("Invalid Feed URL");
            return parseRss(channel, children(root, "item"), feedUrl);
        }
        throw new FeedException("Invalid Feed URL");
    }

    // ------------------------------------------------------------------- RSS

    private ParsedFeed parseRss(Element channel, List<Element> items, String feedUrl) {
        List<Author> feedAuthors = new ArrayList<>();
        addAuthor(feedAuthors, text(child(channel, "managingEditor")));
        for (Element c : children(channel, NS_DC, "creator")) addAuthor(feedAuthors, text(c));

        FeedInfo info = new FeedInfo(
                Html.text(text(child(channel, "title"))),
                Html.text(text(child(channel, "description"))),
                text(child(channel, "link")),
                feedUrl,
                new Details(
                        first(text(child(channel, "language")), text(child(channel, NS_DC, "language"))),
                        texts(children(channel, "category")),
                        feedAuthors,
                        first(text(child(channel, "copyright")), text(child(channel, NS_DC, "rights")))));

        List<FeedEntry> entries = new ArrayList<>();
        for (Element item : items) {
            entries.add(rssEntry(item, feedUrl));
        }
        return new ParsedFeed("rss", info, entries);
    }

    private FeedEntry rssEntry(Element item, String feedUrl) {
        String guid = text(child(item, "guid"));
        String link = Html.resolve(feedUrl, text(child(item, "link")));
        if (link == null && Html.isHttp(guid)) link = guid;

        String descriptionHtml = text(child(item, "description"));
        String contentHtml = text(child(item, NS_CONTENT, "encoded"));
        String html = first(contentHtml, descriptionHtml);
        Instant date = parseDate(first(text(child(item, "pubDate")), text(child(item, NS_DC, "date"))));

        List<Author> authors = new ArrayList<>();
        addAuthor(authors, text(child(item, "author")));
        for (Element c : children(item, NS_DC, "creator")) addAuthor(authors, text(c));

        Image image = mediaImage(item, feedUrl);
        if (image == null) {
            for (Element enc : children(item, "enclosure")) {
                String url = Html.resolve(feedUrl, enc.getAttribute("url"));
                if (Html.isHttp(url) && (enc.getAttribute("type").startsWith("image/") || looksLikeImage(url))) {
                    image = new Image(url, null, null);
                    break;
                }
            }
        }
        if (image == null) image = Html.firstImage(html, first(link, feedUrl));

        return entry(Html.text(text(child(item, "title"))), link, descriptionHtml, html,
                first(guid, link), image, texts(children(item, "category")), authors, date);
    }

    // ------------------------------------------------------------------- ATOM

    private ParsedFeed parseAtom(Element feed, String feedUrl) {
        String language = feed.getAttributeNS(XMLConstants.XML_NS_URI, "lang");
        FeedInfo info = new FeedInfo(
                Html.text(atomText(child(feed, NS_ATOM, "title"))),
                Html.text(atomText(child(feed, NS_ATOM, "subtitle"))),
                Html.resolve(feedUrl, atomLink(feed, "alternate")),
                feedUrl,
                new Details(language.isBlank() ? null : language,
                        atomCategories(feed), atomAuthors(feed), Html.text(atomText(child(feed, NS_ATOM, "rights")))));

        List<FeedEntry> entries = new ArrayList<>();
        for (Element e : children(feed, NS_ATOM, "entry")) {
            String link = Html.resolve(feedUrl, atomLink(e, "alternate"));
            String summaryHtml = atomText(child(e, NS_ATOM, "summary"));
            String contentHtml = atomText(child(e, NS_ATOM, "content"));
            String html = first(contentHtml, summaryHtml);
            Instant date = parseDate(first(text(child(e, NS_ATOM, "published")), text(child(e, NS_ATOM, "updated"))));

            Image image = mediaImage(e, feedUrl);
            if (image == null) {
                for (Element l : children(e, NS_ATOM, "link")) {
                    String href = Html.resolve(feedUrl, l.getAttribute("href"));
                    if ("enclosure".equals(l.getAttribute("rel")) && Html.isHttp(href)
                            && (l.getAttribute("type").startsWith("image/") || looksLikeImage(href))) {
                        image = new Image(href, null, null);
                        break;
                    }
                }
            }
            if (image == null) image = Html.firstImage(html, first(link, feedUrl));

            entries.add(entry(Html.text(atomText(child(e, NS_ATOM, "title"))), link,
                    first(summaryHtml, contentHtml), html, first(text(child(e, NS_ATOM, "id")), link),
                    image, atomCategories(e), atomAuthors(e), date));
        }
        return new ParsedFeed("atom", info, entries);
    }

    /** Atom text construct: for type="xhtml" returns the inner markup, otherwise the (unescaped) text. */
    private String atomText(Element e) {
        if (e == null) return null;
        if (!"xhtml".equalsIgnoreCase(e.getAttribute("type"))) return text(e);
        StringBuilder sb = new StringBuilder();
        NodeList nodes = e.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) sb.append(serialize(nodes.item(i)));
        String s = sb.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static String atomLink(Element parent, String wantedRel) {
        String fallback = null;
        for (Element l : children(parent, NS_ATOM, "link")) {
            String rel = l.getAttribute("rel");
            String href = l.getAttribute("href");
            if (href.isBlank()) continue;
            if ((rel.isBlank() || rel.equals(wantedRel))) {
                if (l.getAttribute("type").isBlank() || l.getAttribute("type").contains("html")) return href;
                if (fallback == null) fallback = href;
            }
        }
        return fallback;
    }

    private static List<Author> atomAuthors(Element parent) {
        List<Author> authors = new ArrayList<>();
        for (Element a : children(parent, NS_ATOM, "author")) {
            String name = text(child(a, NS_ATOM, "name"));
            String email = text(child(a, NS_ATOM, "email"));
            if (name != null || email != null) {
                authors.add(new Author(name, text(child(a, NS_ATOM, "uri")), null, email));
            }
        }
        return authors;
    }

    private static List<String> atomCategories(Element parent) {
        List<String> result = new ArrayList<>();
        for (Element c : children(parent, NS_ATOM, "category")) {
            String term = first(blank(c.getAttribute("label")), blank(c.getAttribute("term")));
            if (term != null) result.add(term);
        }
        return result;
    }

    // ------------------------------------------------------------------- Media RSS

    private static Image mediaImage(Element item, String base) {
        for (String ns : NS_MEDIA) {
            NodeList thumbs = item.getElementsByTagNameNS(ns, "thumbnail");
            for (int i = 0; i < thumbs.getLength(); i++) {
                Element t = (Element) thumbs.item(i);
                String url = Html.resolve(base, t.getAttribute("url"));
                if (Html.isHttp(url)) return new Image(url, toInt(t.getAttribute("width")), toInt(t.getAttribute("height")));
            }
        }
        for (String ns : NS_MEDIA) {
            NodeList contents = item.getElementsByTagNameNS(ns, "content");
            for (int i = 0; i < contents.getLength(); i++) {
                Element c = (Element) contents.item(i);
                String url = Html.resolve(base, c.getAttribute("url"));
                boolean isImage = c.getAttribute("type").startsWith("image/")
                        || "image".equalsIgnoreCase(c.getAttribute("medium")) || looksLikeImage(url);
                if (isImage && Html.isHttp(url)) {
                    return new Image(url, toInt(c.getAttribute("width")), toInt(c.getAttribute("height")));
                }
            }
        }
        return null;
    }

    // =================================================================== JSON Feed

    private ParsedFeed parseJsonFeed(byte[] body, String feedUrl) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (Exception e) {
            throw new FeedException("Invalid Feed URL", e);
        }
        if (!root.path("version").asText("").startsWith("https://jsonfeed.org/version/")) {
            throw new FeedException("Invalid Feed URL");
        }
        FeedInfo info = new FeedInfo(
                str(root, "title"),
                str(root, "description"),
                str(root, "home_page_url"),
                feedUrl,
                new Details(str(root, "language"), List.of(), jsonAuthors(root), null));

        List<FeedEntry> entries = new ArrayList<>();
        for (JsonNode item : root.path("items")) {
            String link = first(str(item, "url"), str(item, "external_url"));
            String html = str(item, "content_html");
            String plain = str(item, "content_text");
            String summary = str(item, "summary");
            String imageUrl = first(str(item, "image"), str(item, "banner_image"));
            Instant date = parseDate(first(str(item, "date_published"), str(item, "date_modified")));

            List<String> tags = new ArrayList<>();
            item.path("tags").forEach(t -> tags.add(t.asText()));

            Image image = Html.isHttp(imageUrl) ? new Image(imageUrl, null, null) : Html.firstImage(html, link);
            entries.add(new FeedEntry(
                    first(str(item, "title"), null),
                    link,
                    first(summary, Html.text(first(html, plain))),
                    new Content(first(plain, Html.text(html)), html),
                    first(str(item, "id"), link),
                    image == null ? Image.NONE : image,
                    new Details(str(item, "language"), tags, jsonAuthors(item), null),
                    date == null ? null : TIME_FORMAT.format(date),
                    date == null ? null : date.getEpochSecond()));
        }
        return new ParsedFeed("json", info, entries);
    }

    private static List<Author> jsonAuthors(JsonNode node) {
        List<Author> result = new ArrayList<>();
        if (node.path("authors").isArray()) {
            node.path("authors").forEach(a -> result.add(new Author(str(a, "name"), str(a, "url"), str(a, "avatar"), null)));
        } else if (node.path("author").isObject()) { // JSON Feed 1.0
            JsonNode a = node.path("author");
            result.add(new Author(str(a, "name"), str(a, "url"), str(a, "avatar"), null));
        }
        return result;
    }

    private static String str(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isTextual() && !v.asText().isBlank() ? v.asText() : null;
    }

    // =================================================================== shared

    private static FeedEntry entry(String title, String link, String descriptionHtml, String html, String guid,
                                   Image image, List<String> categories, List<Author> authors, Instant date) {
        return new FeedEntry(
                title,
                link,
                Html.text(descriptionHtml),
                new Content(Html.text(html), html),
                guid,
                image == null ? Image.NONE : image,
                new Details(null, categories, authors, null),
                date == null ? null : TIME_FORMAT.format(date),
                date == null ? null : date.getEpochSecond());
    }

    /** Parses RFC 822 (RSS) and ISO 8601 (Atom, JSON Feed) dates; returns null when unparseable. */
    static Instant parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim().replaceAll("\\s*\\(.*\\)$", "").replaceAll("\\s+", " ");

        // RFC 822 / 1123: "Mon, 31 Jan 2022 20:46:00 +0100"
        String rfc = s.replaceAll("([+-]\\d{2}):(\\d{2})$", "$1$2");
        int space = rfc.lastIndexOf(' ');
        if (space > 0 && ZONES.containsKey(rfc.substring(space + 1).toUpperCase(Locale.ROOT))) {
            rfc = rfc.substring(0, space + 1) + ZONES.get(rfc.substring(space + 1).toUpperCase(Locale.ROOT));
        }
        try {
            return ZonedDateTime.parse(rfc, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (Exception ignored) {
            // try ISO next
        }

        String iso = s.length() > 10 && s.charAt(10) == ' ' ? s.substring(0, 10) + "T" + s.substring(11) : s;
        try { return OffsetDateTime.parse(iso).toInstant(); } catch (Exception ignored) { }
        try { return ZonedDateTime.parse(iso).toInstant(); } catch (Exception ignored) { }
        try { return LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC); } catch (Exception ignored) { }
        try { return LocalDate.parse(iso).atStartOfDay().toInstant(ZoneOffset.UTC); } catch (Exception ignored) { }
        return null;
    }

    private static DocumentBuilderFactory secureFactory() {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setXIncludeAware(false);
        f.setExpandEntityReferences(false);
        try {
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true); // entity expansion limits
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        } catch (ParserConfigurationException | IllegalArgumentException e) {
            throw new IllegalStateException("XML parser does not support secure configuration", e);
        }
        return f;
    }

    private static String serialize(Node node) {
        try {
            TransformerFactory tf = TransformerFactory.newInstance();
            tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
            Transformer t = tf.newTransformer();
            t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            StringWriter out = new StringWriter();
            t.transform(new DOMSource(node), new StreamResult(out));
            // Drop the XHTML namespace declarations the serializer adds.
            return out.toString().replaceAll(" xmlns(:\\w+)?=\"[^\"]*\"", "");
        } catch (Exception e) {
            return node.getTextContent();
        }
    }

    /** RSS core element: no namespace, the RSS 1.0 namespace, or any namespace that is not a known extension. */
    private static boolean isCore(Element e) {
        String ns = e.getNamespaceURI();
        return ns == null || NS_RSS1.equals(ns) || !EXTENSION_NS.contains(ns);
    }

    private static List<Element> children(Element parent, String local) {
        List<Element> result = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && local.equals(localName(e)) && isCore(e)) result.add(e);
        }
        return result;
    }

    private static List<Element> children(Element parent, String ns, String local) {
        List<Element> result = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && local.equals(localName(e)) && ns.equals(e.getNamespaceURI())) result.add(e);
        }
        return result;
    }

    private static Element child(Element parent, String local) {
        List<Element> list = children(parent, local);
        return list.isEmpty() ? null : list.get(0);
    }

    private static Element child(Element parent, String ns, String local) {
        List<Element> list = children(parent, ns, local);
        return list.isEmpty() ? null : list.get(0);
    }

    private static String localName(Node n) {
        return n.getLocalName() != null ? n.getLocalName() : n.getNodeName();
    }

    private static String text(Element e) {
        return e == null ? null : blank(e.getTextContent().trim());
    }

    private static List<String> texts(List<Element> elements) {
        List<String> result = new ArrayList<>();
        for (Element e : elements) {
            String t = text(e);
            if (t != null) result.add(t);
        }
        return result;
    }

    private static void addAuthor(List<Author> authors, String value) {
        if (value == null) return;
        // RSS form "email@example.com (Name)"
        String name = value;
        String email = null;
        int open = value.indexOf('(');
        if (value.contains("@") && open > 0 && value.endsWith(")")) {
            email = value.substring(0, open).trim();
            name = value.substring(open + 1, value.length() - 1).trim();
        } else if (value.contains("@") && !value.contains(" ")) {
            email = value;
            name = null;
        }
        authors.add(new Author(name, null, null, email));
    }

    private static boolean looksLikeImage(String url) {
        if (url == null) return false;
        int q = url.indexOf('?');
        return IMAGE_EXT.matcher(q >= 0 ? url.substring(0, q) : url).matches();
    }

    private static boolean looksLikeJson(byte[] body) {
        for (int i = 0; i < Math.min(body.length, 64); i++) {
            int b = body[i] & 0xFF;
            if (b == 0xEF || b == 0xBB || b == 0xBF || Character.isWhitespace(b)) continue; // BOM / whitespace
            return b == '{';
        }
        return false;
    }

    private static Integer toInt(String value) {
        try {
            return value == null || value.isBlank() ? null : Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    @SafeVarargs
    private static <T> T first(T... values) {
        for (T v : values) if (v != null) return v;
        return null;
    }
}
