import { useEffect, useRef, useState } from 'react';
import ArticleCard from './ArticleCard';
import { myTopicPath } from '../router';

/** Firefox new tab "Popular Today" style: 4 equal columns x 2 rows, image on top of every card. */
export const ARTICLES_PER_SECTION = 8;

/** One of the visitor's own topics: the heading links to the private topic page. */
export default function TopicSection({ topic, articles, onRefresh, personal = true }) {
  const href = myTopicPath(topic);
  const headingId = `my-topic-${topic}`;
  const [menuOpen, setMenuOpen] = useState(false);
  const menuRef = useRef(null);

  useEffect(() => {
    if (!menuOpen) return undefined;
    const close = (e) => {
      if (menuRef.current && !menuRef.current.contains(e.target)) setMenuOpen(false);
    };
    const onKey = (e) => { if (e.key === 'Escape') setMenuOpen(false); };
    document.addEventListener('mousedown', close);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('mousedown', close);
      document.removeEventListener('keydown', onKey);
    };
  }, [menuOpen]);

  return (
    <section className="topic-section" aria-labelledby={headingId}>
      <header className="topic-header">
        <h2 id={headingId}>
          <a className="topic-link" href={href}>{topic}</a>
          <span className="badge-mine">Your feeds</span>
        </h2>
        <div className="topic-actions">
          <div className="menu-wrap" ref={menuRef}>
            <button
              type="button"
              className="btn btn-icon"
              aria-label={`More options for ${topic}`}
              aria-haspopup="menu"
              aria-expanded={menuOpen}
              onClick={() => setMenuOpen((open) => !open)}
            >
              &middot;&middot;&middot;
            </button>
            {menuOpen && (
              <ul className="menu" role="menu">
                <li role="none">
                  <button type="button" role="menuitem" onClick={() => { setMenuOpen(false); onRefresh(); }}>
                    Refresh
                  </button>
                </li>
              </ul>
            )}
          </div>
        </div>
      </header>

      {articles.length === 0 ? (
        <p className="empty">No stories yet. Feeds are refreshed every few minutes.</p>
      ) : (
        <div className="topic-grid">
          {articles.slice(0, ARTICLES_PER_SECTION).map((article) => (
            <ArticleCard key={article.id} article={article} personal={personal} />
          ))}
        </div>
      )}
    </section>
  );
}
