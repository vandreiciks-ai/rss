import { useCallback, useEffect, useState } from 'react';
import rssService from '../services/rssService';
import ArticleCard from './ArticleCard';
import FeedRulesForm from './FeedRulesForm';
import LinkRow from './LinkRow';
import { ARTICLES_PER_SECTION } from './TopicSection';

/** Shown after a feed is created: public links, filters and a preview of the posts. */
export default function ResultFeed({ feed, onReset }) {
  const [links, setLinks] = useState(null);
  const [linksError, setLinksError] = useState(null);
  const [articles, setArticles] = useState(null);
  const [previewError, setPreviewError] = useState(null);
  const [rulesOpen, setRulesOpen] = useState(false);

  useEffect(() => {
    let cancelled = false;
    setLinks(null);
    setLinksError(null);
    rssService.getTopicLinks(feed.topic)
      .then((l) => { if (!cancelled) setLinks(l); })
      .catch((e) => { if (!cancelled) setLinksError(e.message); });
    return () => { cancelled = true; };
  }, [feed.topic]);

  const loadPreview = useCallback(async () => {
    setArticles(null);
    setPreviewError(null);
    try {
      setArticles(await rssService.getMyArticles({ topic: feed.topic }, 0, ARTICLES_PER_SECTION));
    } catch (e) {
      setPreviewError(e.message);
    }
  }, [feed.topic]);

  useEffect(() => { loadPreview(); }, [loadPreview]);

  return (
    <section className="result-feed" aria-labelledby="result-feed-title">
      <h2 id="result-feed-title" className="manager-title">{feed.title}</h2>
      <p className="manager-note">Saved under the topic “{feed.topic}”.</p>
      <p className="result-feed-saved" role="status">Saved to My feeds</p>

      <div className="result-feed-links">
        {links && (
          <>
            <LinkRow label="RSS" topic={feed.topic} value={links.rssUrl} />
            <LinkRow label="Atom" topic={feed.topic} value={links.atomUrl} />
            <LinkRow label="JSON Feed" topic={feed.topic} value={links.jsonUrl} />
          </>
        )}
        {!links && !linksError && <p className="manager-note">Loading links…</p>}
        {linksError && <p className="error" role="alert">{linksError}</p>}
        <p className="manager-note">Anyone with these links can read this feed in any RSS reader.</p>
      </div>

      <div className="result-feed-actions">
        <button type="button" className="btn" onClick={() => setRulesOpen(true)}>Add filters</button>
        <button type="button" className="btn" onClick={onReset}>Create another</button>
      </div>

      {rulesOpen && (
        <FeedRulesForm key={feed.feedId} title={feed.title}
                       load={() => rssService.getMyFeedRules(feed.feedId)}
                       save={(r) => rssService.updateMyFeedRules(feed.feedId, r)}
                       hideOptions={['hideDuplicateDescriptions']}
                       onClose={() => { setRulesOpen(false); loadPreview(); }} />
      )}

      <h3 className="manager-title">Preview</h3>
      {previewError && <p className="error" role="alert">{previewError}</p>}
      {!previewError && articles === null && <p className="empty">Loading…</p>}
      {articles && articles.length === 0 && (
        <p className="empty">No posts yet. New posts appear after the next refresh.</p>
      )}
      {articles && articles.length > 0 && (
        <div className="topic-grid">
          {articles.map((a) => <ArticleCard key={a.id} article={a} personal />)}
        </div>
      )}
    </section>
  );
}
