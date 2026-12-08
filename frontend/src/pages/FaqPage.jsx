import { useEffect } from 'react';
import BrandLogo from '../components/BrandLogo';
import SiteFooter from '../components/SiteFooter';
import { faqPath, homePath, myHomePath } from '../router';

const TITLE = 'FAQ – RSS Feed Screen';

// Numbers below mirror backend/src/main/resources/application.properties and Builder.jsx:
// rss.visitor.max-feeds=15, rss.visitor.adds-per-hour-per-ip=10, rss.visitor.inactive-days=180,
// rss.generate.resolves-per-hour-per-ip=30, rss.public.max-items=50, rss.public.cache-seconds=300,
// rss.refresh.interval-ms=900000 (15 min), rss.retention-days=7, rss.section.max-per-source=2,
// Builder MAX_SOURCES=10.
const GROUPS = [
  {
    id: 'getting-started',
    title: 'Getting started',
    items: [
      {
        q: 'What is RSS?',
        a: 'RSS is a standard format that lets a site publish a list of its newest posts. A feed reader checks that list for you, so you read everything in one place without visiting each site. Atom and JSON Feed do the same job in a different format.',
      },
      {
        q: 'What does RSS Feed Screen do?',
        a: 'It turns a website, a YouTube channel or a public Telegram channel into a clean feed. You preview the latest posts, filter out what you do not want, and get a link that works in any feed reader. Many sites already publish a feed; for those, RSS Feed Screen finds it for you and adds filters and a stable link.',
      },
      {
        q: 'Do I need an account?',
        a: 'No. Your feeds are tied to an anonymous cookie in this browser. If you clear your cookies or open the site on another device, you start with an empty list. Visitors who have not been seen for 180 days are removed together with their feeds.',
      },
      {
        q: 'How do I create my first feed?',
        a: 'On the home page, paste a website address, a feed URL, a YouTube channel or a public Telegram channel into the box and press "Create feed". The feed is saved to My feeds straight away and you see a preview. Add filters if you like, then copy the feed link into your reader.',
      },
      {
        q: 'Where do I find my feeds?',
        a: 'Open "My feeds" in the menu (the /my page). Use "Manage my feeds" there to add feeds, set filters, remove feeds or get their public links.',
      },
      {
        q: 'Can stories open in the same tab?',
        a: 'Yes. Stories open in a new tab by default. Use the "Open stories" switch at the top of My feeds to open them in the same tab instead; your choice is saved in this browser.',
      },
    ],
  },
  {
    id: 'sources',
    title: 'Sources',
    items: [
      {
        q: 'Which sites work?',
        a: 'Sites that publish an RSS, Atom or JSON feed. RSS Feed Screen looks for the feed links in the page and tries common feed addresses. YouTube channels work with a channel link or an @handle, and YouTube playlists work too. Public Telegram channels work as well.',
      },
      {
        q: 'Can I follow a Telegram channel?',
        a: 'Yes, if it is a public channel. Paste its link, for example t.me/telegram, and you get a feed of its latest posts with text, images and a link to each post. Private channels, groups and invite links can\'t be followed. A few channels turn off their public web preview; those can\'t be followed either.',
      },
      {
        q: 'Why can I not add Reddit?',
        a: 'Reddit turned off its RSS feeds in November 2026, so there is nothing to read. Reddit addresses are rejected with a message.',
      },
      {
        q: 'Why not Instagram, TikTok, Facebook, LinkedIn or X?',
        a: 'These networks do not offer open feeds, so there is no reliable way to follow them in a feed reader. Public Telegram channels are the exception and are supported.',
      },
      {
        q: 'Can I follow a keyword or a news search?',
        a: 'Not at the moment. You add a specific site, feed, YouTube channel or public Telegram channel, and then use keyword filters to narrow it down.',
      },
      {
        q: 'What if no feed is found?',
        a: 'Try the homepage of the site instead of a deep link. If you know the feed address, paste that instead. Some sites simply do not publish a feed.',
      },
      {
        q: 'What is the catalog?',
        a: 'The "Browse sources" section on the home page lists ready-made sources. Pick one to fill the box automatically, or choose a helper (for example YouTube or Telegram) to build your own address.',
      },
    ],
  },
  {
    id: 'filters',
    title: 'Filters and rules',
    items: [
      {
        q: 'What can I filter?',
        a: 'Hide posts that lack an image, a description, a date or a secure (https) link. Add whitelist keywords (keep only posts containing at least one) and blacklist keywords (hide posts containing any). For keywords you choose where to look: title, description, link or image URL. The blacklist wins when a post matches both. You can also clean titles: remove the source name automatically, or remove text you list.',
      },
      {
        q: 'Do filters change the feed for other people?',
        a: 'No. Filters only change your own view and your own public links. The source feed stays as it is.',
      },
      {
        q: 'Do filters apply to older posts?',
        a: 'Yes. Rules are applied when your feeds are shown, so a new rule also affects posts that were already collected.',
      },
      {
        q: 'Why do I see at most 2 posts from one source in a section?',
        a: 'Sections on My feeds limit each source to 2 posts so one busy site does not fill the whole section. The limit is soft: if a section has fewer posts than it can show, the skipped posts fill the free places, so a section with a single source still fills up.',
      },
      {
        q: 'Are duplicate stories removed?',
        a: 'Yes. When several sources publish near-identical headlines, only one of them is shown in your sections.',
      },
    ],
  },
  {
    id: 'combining',
    title: 'Combining feeds',
    items: [
      {
        q: 'What is the Builder?',
        a: 'The Builder on the home page combines several sources into one feed with a name you choose. Each source keeps its own filters, and the combined feed shares one public link.',
      },
      {
        q: 'How many sources can I combine?',
        a: 'Up to 10 sources in one combined feed. Your free plan limit on feeds also applies.',
      },
      {
        q: 'Does a combined feed get its own link?',
        a: 'Yes. Each combined feed has one public link, in RSS, Atom and JSON format.',
      },
    ],
  },
  {
    id: 'public-links',
    title: 'Public links',
    items: [
      {
        q: 'What are the RSS, Atom and JSON links?',
        a: 'Each of your topics has a public link in three formats. A single feed you create gets its own topic, and a combined feed from the Builder shares one topic. Use the format your reader prefers; RSS works almost everywhere.',
      },
      {
        q: 'How do I use a link in a reader?',
        a: 'Copy the link and paste it into the "add feed" or "subscribe" box of your reader, for example Feedly, Inoreader, Thunderbird or NetNewsWire.',
      },
      {
        q: 'Who can see my links?',
        a: 'Anyone who has the link can read the feed. The links are not listed in search engines, but anyone you share one with can read it, so keep it to yourself if you want it private.',
      },
      {
        q: 'How do I stop a link from working?',
        a: 'Use "Regenerate link" in "Manage my feeds". The old links stop working and you get new ones.',
      },
      {
        q: 'How many items does a link show?',
        a: 'Up to 50 of the newest items. Readers may cache a link for a few minutes (5 minutes by default).',
      },
      {
        q: 'How often do feeds update?',
        a: 'All followed feeds are fetched again every 15 minutes. New posts then appear in your links and on your My feeds page.',
      },
      {
        q: 'How long are posts kept?',
        a: 'For 7 days. Older posts are deleted and are not stored in the first place.',
      },
    ],
  },
  {
    id: 'limits',
    title: 'Limits and plans',
    items: [
      {
        q: 'How many feeds can I follow?',
        a: 'The free plan lets you follow up to 15 feeds, with filters and public links included.',
      },
      {
        q: 'What happens at the limit?',
        a: 'You cannot add another feed until you remove one. Everything you already follow keeps working.',
      },
      {
        q: 'Will there be a paid plan?',
        a: 'A paid plan with more feeds is planned. It is not available yet.',
      },
      {
        q: 'Are there other limits?',
        a: 'To prevent abuse, one IP address can add up to 10 feeds per hour and run up to 30 lookups or previews per hour in the generator. Normal use stays well below this.',
      },
    ],
  },
  {
    id: 'privacy',
    title: 'Privacy',
    items: [
      {
        q: 'What do you store?',
        a: 'A hash of your anonymous cookie id, your list of feeds and your rules. Your IP address is not stored. It is kept in memory for up to one hour only, to limit abuse.',
      },
      {
        q: 'Do you show ads or track me?',
        a: 'There are no ads and no accounts. The anonymous cookie remembers your feeds in this browser. Google Analytics, which counts visits and pages, loads only if you accept it in the cookie banner; you can change this any time under Cookie settings at the bottom of the page.',
      },
    ],
  },
  {
    id: 'troubleshooting',
    title: 'Troubleshooting',
    items: [
      {
        q: 'My feed shows an error. What can I do?',
        a: 'The site may be down for a moment or may have changed its feed address. Try again later. If it keeps failing, create the feed again from the site homepage or paste the new feed address.',
      },
      {
        q: 'New posts do not appear yet.',
        a: 'Feeds are fetched every 15 minutes, and a newly added feed can take a short while to fill. Your reader also checks on its own schedule, and links can be cached for a few minutes. Also check that your filters are not hiding the posts.',
      },
      {
        q: 'A site blocks RSS Feed Screen.',
        a: 'Some sites block automated readers, and we cannot get around that. Try the site\'s official feed address if it has one.',
      },
    ],
  },
];

const FAQ_JSON_LD = JSON.stringify({
  '@context': 'https://schema.org',
  '@type': 'FAQPage',
  mainEntity: GROUPS.flatMap((g) => g.items).map((item) => ({
    '@type': 'Question',
    name: item.q,
    acceptedAnswer: { '@type': 'Answer', text: item.a },
  })),
}).replace(/</g, '\\u003c');

export default function FaqPage() {
  useEffect(() => { document.title = TITLE; }, []);

  return (
    <div className="landing">
      <header className="landing-header">
        <div className="landing-header-inner">
          <BrandLogo href={homePath()} />
          <nav className="landing-nav" aria-label="Main">
            <a href={`${homePath()}#create`}>Create feed</a>
            <a href={`${homePath()}#catalog`}>Browse sources</a>
            <a href={faqPath()} aria-current="page">FAQ</a>
            <a className="landing-nav-cta" href={myHomePath()}>My feeds</a>
          </nav>
        </div>
      </header>

      <main className="landing-section faq-page">
        <h1>Frequently asked questions</h1>
        <p className="landing-section-lead">
          Short answers about creating feeds, filters, public links, limits and privacy.
        </p>

        <nav className="faq-toc" aria-label="Question groups">
          <ul>
            {GROUPS.map((g) => (
              <li key={g.id}><a href={`#${g.id}`}>{g.title}</a></li>
            ))}
          </ul>
        </nav>

        {GROUPS.map((g) => (
          <section key={g.id} id={g.id} className="faq-group landing-faq" aria-labelledby={`${g.id}-title`}>
            <h2 id={`${g.id}-title`}>{g.title}</h2>
            {g.items.map((item) => (
              <div key={item.q} className="faq-item">
                <h3>{item.q}</h3>
                <p>{item.a}</p>
              </div>
            ))}
          </section>
        ))}
      </main>

      <SiteFooter />
      <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: FAQ_JSON_LD }} />
    </div>
  );
}
