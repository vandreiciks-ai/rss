import { useEffect, useMemo, useState } from 'react';
import generateService from '../services/generateService';

const ALL = 'All';

const HELPER_HINTS = {
  youtube: 'Paste a channel link or @handle',
  telegram: 'Paste a public channel link',
};

// Same favicon approach as ArticleCard.jsx.
function faviconUrl(domain) {
  return `https://www.google.com/s2/favicons?domain=${encodeURIComponent(domain)}&sz=64`;
}

function CatalogIcon({ domain, name }) {
  const [failed, setFailed] = useState(false);
  if (domain && !failed) {
    return (
      <img
        className="catalog-icon"
        src={faviconUrl(domain)}
        alt=""
        width="32"
        height="32"
        loading="lazy"
        onError={() => setFailed(true)}
      />
    );
  }
  return (
    <span className="catalog-icon catalog-icon-letter" aria-hidden="true">
      {(name || '?').charAt(0).toUpperCase()}
    </span>
  );
}

/**
 * Browsable list of ready-made sources. Source cards call onPickFeedUrl(feedUrl, name);
 * helper cards (youtube, telegram) call onPickHelper(kind).
 */
export default function Catalog({ onPickFeedUrl, onPickHelper }) {
  const [catalog, setCatalog] = useState(null);
  const [error, setError] = useState(null);
  const [category, setCategory] = useState(ALL);
  const [query, setQuery] = useState('');

  useEffect(() => {
    let cancelled = false;
    generateService
      .getCatalog()
      .then((data) => { if (!cancelled) setCatalog(data); })
      .catch((e) => { if (!cancelled) setError(e?.message || 'Could not load the catalog.'); });
    return () => { cancelled = true; };
  }, []);

  const visible = useMemo(() => {
    if (!catalog) return [];
    const q = query.trim().toLowerCase();
    return (catalog.entries || []).filter((e) => {
      if (category !== ALL && !(e.categories || []).includes(category)) return false;
      return !q || (e.name || '').toLowerCase().includes(q);
    });
  }, [catalog, category, query]);

  if (error) return <p role="alert" className="error">{error}</p>;
  if (!catalog) return <p className="catalog-loading">Loading sources…</p>;

  const pick = (entry) => {
    if (entry.helperKind) onPickHelper?.(entry.helperKind);
    else onPickFeedUrl?.(entry.feedUrl, entry.name);
  };

  return (
    <section className="catalog" aria-labelledby="catalog-heading">
      <nav className="catalog-sidebar" aria-label="Categories">
        <h3 className="catalog-sidebar-title">Categories</h3>
        <ul className="catalog-categories">
          {[ALL, ...(catalog.categories || [])].map((c) => (
            <li key={c}>
              <button
                type="button"
                className="catalog-category"
                aria-pressed={c === category}
                onClick={() => setCategory(c)}
              >
                {c}
              </button>
            </li>
          ))}
        </ul>
      </nav>
      <div className="catalog-main">
        <div className="catalog-head">
          <h2 id="catalog-heading" className="catalog-heading">{category}</h2>
          <label className="catalog-search">
            <span className="catalog-search-label">Search sources</span>
            <input
              type="search"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </label>
        </div>
        {visible.length === 0 ? (
          <p className="catalog-empty">No sources match. You can still paste any website above.</p>
        ) : (
          <div className="catalog-grid">
            {visible.map((entry) => (
              <button
                type="button"
                key={`${entry.helperKind || entry.feedUrl}|${entry.name}`}
                className="catalog-card"
                onClick={() => pick(entry)}
              >
                <CatalogIcon domain={entry.helperKind ? null : entry.siteDomain} name={entry.name} />
                <span className="catalog-card-text">
                  <span className="catalog-card-name">{entry.name}</span>
                  <span className="catalog-card-sub">
                    {entry.helperKind ? HELPER_HINTS[entry.helperKind] || '' : entry.siteDomain}
                  </span>
                </span>
              </button>
            ))}
          </div>
        )}
      </div>
    </section>
  );
}
