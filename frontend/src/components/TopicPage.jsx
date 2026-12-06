import { useCallback, useEffect, useRef, useState } from 'react';
import { restoreScroll, takeSavedScroll } from '../scrollMemory';
import rssService from '../services/rssService';
import ArticleCard from './ArticleCard';
import { myHomePath } from '../router';

const PAGE_SIZE = 24;

/**
 * Newest-first list with "Load more".
 * kind="my-topic": the visitor's own feeds in one of their topics.
 * kind="my-feed":  one of the visitor's own feeds (name holds the feed id).
 */
export default function TopicPage({ kind, name }) {
  const [articles, setArticles] = useState([]);
  const [page, setPage] = useState(0);
  const [hasMore, setHasMore] = useState(true);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const savedScroll = useRef(undefined);
  if (savedScroll.current === undefined) savedScroll.current = takeSavedScroll();

  const loadPage = useCallback(async (pageToLoad) => {
    setLoading(true);
    try {
      const filter = kind === 'my-topic' ? { topic: name } : { feedId: name };
      const batch = await rssService.getMyArticles(filter, pageToLoad, PAGE_SIZE);
      setArticles((prev) => {
        // Skip duplicates in case new articles arrived between pages and shifted the list.
        const base = pageToLoad === 0 ? [] : prev;
        const seen = new Set(base.map((a) => a.id));
        return [...base, ...batch.filter((a) => !seen.has(a.id))];
      });
      setPage(pageToLoad);
      setHasMore(batch.length === PAGE_SIZE);
      setError(null);
    } catch (e) {
      setError(e.message);
    } finally {
      setLoading(false);
    }
  }, [kind, name]);

  useEffect(() => {
    loadPage(0);
    if (savedScroll.current === null) window.scrollTo(0, 0);
  }, [loadPage]);

  // Back from an article: return to the saved position once the first page has rendered.
  useEffect(() => {
    if (savedScroll.current === null || loading || articles.length === 0) return;
    restoreScroll(savedScroll.current);
    savedScroll.current = null;
  }, [loading, articles]);

  const isTopic = kind === 'my-topic';
  const groups = new Set(articles.map((a) => (isTopic ? a.sourceName : a.topic))).size;
  const meta = isTopic
    ? `${articles.length} stories from ${groups} sources · newest first`
    : `${articles.length} stories in ${groups} topics · newest first`;

  // For "my-feed" the route holds the feed id; show the source name from the articles instead.
  const heading = kind === 'my-feed' ? (articles[0]?.sourceName ?? 'My feed') : name;

  useEffect(() => {
    document.title = `${heading} – RSS Reader`;
  }, [heading]);

  return (
    <section className="topic-section" aria-labelledby="list-page-title">
      <a className="back-link" href={myHomePath()}>&larr; My feeds</a>
      <header className="topic-header">
        <div>
          <h2 id="list-page-title">
            {heading}
            <span className="badge-mine">Your feeds</span>
          </h2>
          {articles.length > 0 && <p className="topic-meta">{meta}</p>}
        </div>
      </header>

      {error && <p className="error" role="alert">{error}</p>}

      {articles.length > 0 && (
        <div className="topic-grid">
          {articles.map((article) => (
            <ArticleCard key={article.id} article={article} showTime showTopic={!isTopic} personal />
          ))}
        </div>
      )}

      {!loading && !error && articles.length === 0 && (
        <p className="empty">No stories yet.</p>
      )}

      <div className="load-more">
        {loading && <p className="empty">Loading…</p>}
        {!loading && hasMore && articles.length > 0 && (
          <button type="button" className="btn" onClick={() => loadPage(page + 1)}>Load more</button>
        )}
      </div>
    </section>
  );
}
