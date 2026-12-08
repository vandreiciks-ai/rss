import { useCallback, useEffect, useRef, useState } from 'react';
import Generator from '../components/Generator';
import Builder from '../components/Builder';
import Catalog from '../components/Catalog';
import BrandLogo from '../components/BrandLogo';
import SiteFooter from '../components/SiteFooter';
import { faqPath, homePath, myHomePath } from '../router';

const TITLE = 'RSS Feed Screen – Create RSS feeds from websites, YouTube and Telegram';

const TABS = [
  { id: 'generator', label: 'Generator' },
  { id: 'builder', label: 'Builder' },
];

const HELPER_PREFILL = { youtube: 'youtube.com/@', telegram: 'https://t.me/' };

const STEPS = [
  { title: 'Paste', text: 'Enter a website address, a feed URL, a YouTube channel or a public Telegram channel.' },
  { title: 'Preview and filter', text: 'Check the latest posts, then keep only what you want with simple filters.' },
  { title: 'Copy your feed link', text: 'Add the link to your RSS reader. New posts show up there on their own.' },
];

const FAQ = [
  {
    q: 'What is RSS?',
    a: 'RSS is a standard format that lets a site publish a list of its newest posts. A feed reader checks that list for you, so you read everything in one place without visiting each site.',
  },
  {
    q: 'Is it free?',
    a: 'Yes. The free plan lets you follow up to 15 feeds, with filters and public links included. A paid plan with more feeds is planned.',
  },
  {
    q: 'Do I need an account?',
    a: 'No. Your feeds are saved in this browser through an anonymous cookie, so there is nothing to sign up for.',
  },
];

function scrollToCreate() {
  const el = document.getElementById('create');
  if (!el) return;
  const reduce = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
  el.scrollIntoView({ behavior: reduce ? 'auto' : 'smooth', block: 'start' });
}

function focusGeneratorInput() {
  // The Generator mounts after the tab switch renders, so wait a tick.
  setTimeout(() => document.getElementById('generator-input')?.focus({ preventScroll: true }), 50);
}

/** Renders the Catalog only once its section is close to the viewport, so icons are not loaded up front. */
function LazyCatalog(props) {
  const holder = useRef(null);
  const [show, setShow] = useState(() => typeof IntersectionObserver === 'undefined');

  useEffect(() => {
    if (show || !holder.current) return undefined;
    const el = holder.current;
    const observer = new IntersectionObserver((entries) => {
      if (entries.some((e) => e.isIntersecting)) setShow(true);
    }, { rootMargin: '300px' });
    observer.observe(el);
    return () => observer.disconnect();
  }, [show]);

  if (show) return <Catalog {...props} />;
  return (
    <div ref={holder} className="landing-catalog-placeholder" onPointerDown={() => setShow(true)} onFocus={() => setShow(true)}>
      <button type="button" className="btn" onClick={() => setShow(true)}>Load sources</button>
    </div>
  );
}

export default function LandingPage() {
  const [tab, setTab] = useState('generator');
  const [prefill, setPrefill] = useState({ value: '', seq: 0 });
  const tabRefs = useRef({});

  useEffect(() => { document.title = TITLE; }, []);

  const onTabKeyDown = (e) => {
    const index = TABS.findIndex((t) => t.id === tab);
    let next = null;
    if (e.key === 'ArrowRight') next = (index + 1) % TABS.length;
    else if (e.key === 'ArrowLeft') next = (index - 1 + TABS.length) % TABS.length;
    else if (e.key === 'Home') next = 0;
    else if (e.key === 'End') next = TABS.length - 1;
    if (next === null) return;
    e.preventDefault();
    const id = TABS[next].id;
    setTab(id);
    tabRefs.current[id]?.focus();
  };

  const pickFeedUrl = useCallback((url) => {
    setPrefill((p) => ({ value: url, seq: p.seq + 1 }));
    setTab('generator');
    scrollToCreate();
    focusGeneratorInput();
  }, []);

  const pickHelper = useCallback((kind) => {
    setPrefill((p) => ({ value: HELPER_PREFILL[kind] ?? '', seq: p.seq + 1 }));
    setTab('generator');
    scrollToCreate();
    focusGeneratorInput();
  }, []);

  const startCreating = () => {
    setTab('generator');
    scrollToCreate();
    focusGeneratorInput();
  };

  return (
    <div className="landing">
      <header className="landing-header">
        <div className="landing-header-inner">
          <BrandLogo href={homePath()} />
          <nav className="landing-nav" aria-label="Main">
            <a href="#create">Create feed</a>
            <a href="#catalog">Browse sources</a>
            <a href="#how">How it works</a>
            <a href={faqPath()}>FAQ</a>
            <a className="landing-nav-cta" href={myHomePath()}>My feeds</a>
          </nav>
        </div>
      </header>

      <main>
        <section id="create" className="landing-hero" aria-labelledby="landing-title">
          <h1 id="landing-title">Turn any site into an RSS feed</h1>
          <p className="landing-lead">
            Paste a website, a YouTube channel or a public Telegram channel. Get a clean feed with
            filters and a link that works in any reader.
          </p>
          <ul className="landing-badges" aria-label="Highlights">
            <li>Free</li>
            <li>No sign-up</li>
            <li>Works with any RSS reader</li>
          </ul>

          <div className="landing-tool">
            <div className="landing-tabs" role="tablist" aria-label="Feed tools" onKeyDown={onTabKeyDown}>
              {TABS.map((t) => (
                <button
                  key={t.id}
                  ref={(el) => { tabRefs.current[t.id] = el; }}
                  type="button"
                  role="tab"
                  id={`tab-${t.id}`}
                  className="landing-tab"
                  aria-selected={tab === t.id}
                  aria-controls={`panel-${t.id}`}
                  tabIndex={tab === t.id ? 0 : -1}
                  onClick={() => setTab(t.id)}
                >
                  {t.label}
                </button>
              ))}
            </div>
            <div className="landing-panel" role="tabpanel" id={`panel-${tab}`} aria-labelledby={`tab-${tab}`}>
              {tab === 'generator' ? <Generator initialInput={prefill.value} prefillSeq={prefill.seq} /> : <Builder />}
            </div>
          </div>
        </section>

        <section id="catalog" className="landing-section" aria-labelledby="catalog-title">
          <h2 id="catalog-title">Browse sources</h2>
          <p className="landing-section-lead">Pick a ready-made source to start from, or choose a helper to build your own.</p>
          <LazyCatalog onPickFeedUrl={pickFeedUrl} onPickHelper={pickHelper} />
        </section>

        <section id="how" className="landing-section" aria-labelledby="how-title">
          <h2 id="how-title">How it works</h2>
          <ol className="landing-steps">
            {STEPS.map((s) => (
              <li key={s.title}>
                <h3>{s.title}</h3>
                <p>{s.text}</p>
              </li>
            ))}
          </ol>
        </section>

        <section id="faq" className="landing-section landing-faq" aria-labelledby="faq-title">
          <h2 id="faq-title">Questions?</h2>
          {FAQ.map((item) => (
            <div key={item.q} className="faq-item">
              <h3>{item.q}</h3>
              <p>{item.a}</p>
            </div>
          ))}
          <p className="landing-faq-more"><a href={faqPath()}>Read all questions</a></p>
        </section>

        <section className="landing-cta" aria-labelledby="cta-title">
          <h2 id="cta-title">Ready to make your first feed?</h2>
          <button type="button" className="btn landing-cta-btn" onClick={startCreating}>Create a feed</button>
        </section>
      </main>

      <SiteFooter />
    </div>
  );
}
