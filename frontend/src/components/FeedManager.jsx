import { useCallback, useEffect, useState } from 'react';
import rssService from '../services/rssService';
import FeedRulesForm from './FeedRulesForm';

export default function FeedManager({ onChanged }) {
  const [feeds, setFeeds] = useState([]);
  const [url, setUrl] = useState('');
  const [title, setTitle] = useState('');
  const [topic, setTopic] = useState('');
  const [detected, setDetected] = useState([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [rulesFeed, setRulesFeed] = useState(null);

  const load = useCallback(async () => {
    try {
      setFeeds(await rssService.getFeeds());
    } catch (e) {
      setError(e.message);
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  const run = async (action) => {
    setBusy(true);
    setError(null);
    try {
      await action();
      await load();
      onChanged();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };

  const submit = (e) => {
    e.preventDefault();
    run(async () => {
      await rssService.addFeed({ url, title: title || null, topic });
      setUrl('');
      setTitle('');
      setDetected([]);
    });
  };

  const detect = async () => {
    setBusy(true);
    setError(null);
    try {
      const found = await rssService.detectFeeds(url);
      setDetected(found);
      if (found.length === 0) setError('No feeds found on that site.');
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="manager">
      <form className="manager-form" onSubmit={submit}>
        <label>
          Feed or website URL
          <input type="url" required value={url} onChange={(e) => setUrl(e.target.value)}
                 placeholder="https://example.com/feed.xml" />
        </label>
        <label>
          Topic
          <input type="text" required maxLength={100} value={topic} onChange={(e) => setTopic(e.target.value)}
                 placeholder="Music" list="topic-options" />
          <datalist id="topic-options">
            {[...new Set(feeds.map((f) => f.topic))].map((t) => <option key={t} value={t} />)}
          </datalist>
        </label>
        <label>
          Name (optional)
          <input type="text" maxLength={200} value={title} onChange={(e) => setTitle(e.target.value)} />
        </label>
        <div className="manager-buttons">
          <button type="button" className="btn" disabled={busy || !url} onClick={detect}>Find feeds</button>
          <button type="submit" className="btn btn-primary" disabled={busy}>Add feed</button>
        </div>
      </form>

      {detected.length > 0 && (
        <ul className="detected" aria-label="Detected feeds">
          {detected.map((d) => (
            <li key={d}>
              <button type="button" className="link" onClick={() => { setUrl(d); setDetected([]); }}>{d}</button>
            </li>
          ))}
        </ul>
      )}

      {error && <p className="error" role="alert">{error}</p>}

      {rulesFeed && (
        <FeedRulesForm key={rulesFeed.id} title={rulesFeed.title}
                       load={() => rssService.getFeedRules(rulesFeed.id)}
                       save={(r) => rssService.updateFeedRules(rulesFeed.id, r)}
                       hideOptions={[]}
                       onClose={() => setRulesFeed(null)} />
      )}

      <table className="feed-table">
        <thead>
          <tr><th>Source</th><th>Topic</th><th>Status</th><th><span className="sr-only">Actions</span></th></tr>
        </thead>
        <tbody>
          {feeds.map((f) => (
            <tr key={f.id}>
              <td title={f.url}>{f.title}</td>
              <td>{f.topic}</td>
              <td>{f.lastError ? <span className="error" title={f.lastError}>Error</span> : f.enabled ? 'Active' : 'Paused'}</td>
              <td className="row-actions">
                <button type="button" className="btn" disabled={busy}
                        onClick={() => setRulesFeed(f)}>
                  Rules
                </button>
                <button type="button" className="btn" disabled={busy}
                        onClick={() => run(() => rssService.setFeedEnabled(f.id, !f.enabled))}>
                  {f.enabled ? 'Pause' : 'Resume'}
                </button>
                <button type="button" className="btn" disabled={busy}
                        onClick={() => run(() => rssService.deleteFeed(f.id))}>
                  Remove
                </button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
