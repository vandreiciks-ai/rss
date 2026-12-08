import { useCallback, useEffect, useState } from 'react';
import rssService from '../services/rssService';
import { myFeedPath } from '../router';
import ConfirmDrawer from './ConfirmDrawer';
import FeedRulesForm from './FeedRulesForm';
import LinkRow from './LinkRow';
import PlanUsage from './PlanUsage';

const DEFAULT_TOPIC = 'My feeds';

function TopicLinks({ topic, busy, onError }) {
  const [links, setLinks] = useState(null);
  const [working, setWorking] = useState(false);

  const fetchLinks = async (action) => {
    setWorking(true);
    onError(null);
    try {
      setLinks(await action(topic));
    } catch (e) {
      onError(e.message);
    } finally {
      setWorking(false);
    }
  };

  const regenerate = () => {
    if (!window.confirm('Old links for this topic will stop working. Continue?')) return;
    fetchLinks(rssService.regenerateTopicLinks);
  };

  return (
    <tr>
      <td>{topic}</td>
      <td>
        <div className="row-actions">
          <button type="button" className="btn" disabled={busy || working}
                  aria-label={`Links for ${topic}`} aria-expanded={links !== null}
                  onClick={() => (links ? setLinks(null) : fetchLinks(rssService.getTopicLinks))}>
            {links ? 'Hide links' : 'Links'}
          </button>
          {links && (
            <button type="button" className="btn" disabled={busy || working}
                    aria-label={`Regenerate links for ${topic}`} onClick={regenerate}>
              Regenerate link
            </button>
          )}
        </div>
        {links && (
          <div>
            <LinkRow label="RSS" topic={topic} value={links.rssUrl} />
            <LinkRow label="Atom" topic={topic} value={links.atomUrl} />
            <LinkRow label="JSON Feed" topic={topic} value={links.jsonUrl} />
          </div>
        )}
      </td>
    </tr>
  );
}

/**
 * Lets any visitor add and remove their own feeds. No login: the server remembers this browser
 * through an anonymous cookie, so the feeds are tied to this browser.
 */
export default function MyFeedsManager({ onChanged, onClose }) {
  const [feeds, setFeeds] = useState([]);
  const [url, setUrl] = useState('');
  const [topic, setTopic] = useState('');
  const [title, setTitle] = useState('');
  const [detected, setDetected] = useState([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [rulesFeed, setRulesFeed] = useState(null);
  const [removing, setRemoving] = useState(null);

  const [plan, setPlan] = useState(null);

  const load = useCallback(async () => {
    try {
      const [list, p] = await Promise.all([rssService.getMyFeeds(), rssService.getPlan().catch(() => null)]);
      setFeeds(list);
      setPlan(p);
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

  const move = (index, delta) => {
    const target = index + delta;
    if (target < 0 || target >= feeds.length) return;
    const next = [...feeds];
    [next[index], next[target]] = [next[target], next[index]];
    setFeeds(next);
    run(() => rssService.reorderMyFeeds(next.map((f) => f.feedId)));
  };

  const lastInTopic = removing && feeds.filter((x) => x.topic === removing.topic).length === 1;

  const submit = (e) => {
    e.preventDefault();
    run(async () => {
      await rssService.addMyFeed({ url, title: title || null, topic: topic || DEFAULT_TOPIC });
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

  const isFull = Boolean(plan) && plan.usedFeeds >= plan.maxFeeds;
  const myTopics = [...new Set(feeds.map((f) => f.topic))];

  return (
    <div className="manager">
      <div className="manager-header">
        <h2 className="manager-title">Manage my feeds</h2>
        {onClose && (
          <button type="button" className="btn" aria-label="Close manage my feeds" onClick={onClose}>Close</button>
        )}
      </div>
      <p className="manager-note">
        Add any RSS, Atom or JSON feed. Your feeds are saved for this browser only, without an account.
        They are private and don't appear for other visitors.
      </p>
      <PlanUsage plan={plan} />

      <form className="manager-form" onSubmit={submit}>
        <label>
          Feed, website or Telegram channel URL
          <input type="url" required value={url} onChange={(e) => setUrl(e.target.value)}
                 placeholder="https://example.com/feed.xml" />
        </label>
        <label>
          Your topic
          <input type="text" maxLength={100} value={topic} onChange={(e) => setTopic(e.target.value)}
                 placeholder={DEFAULT_TOPIC} list="my-topic-options" />
          <datalist id="my-topic-options">
            {myTopics.map((t) => <option key={t} value={t} />)}
          </datalist>
        </label>
        <label>
          Name (optional)
          <input type="text" maxLength={200} value={title} onChange={(e) => setTitle(e.target.value)} />
        </label>
        <div className="manager-buttons">
          <button type="button" className="btn" disabled={busy || !url} onClick={detect}>Find feeds</button>
          <button type="submit" className="btn btn-primary" disabled={busy || isFull}>
            {busy ? 'Working…' : 'Add feed'}
          </button>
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
        <FeedRulesForm key={rulesFeed.feedId} title={rulesFeed.title}
                       load={() => rssService.getMyFeedRules(rulesFeed.feedId)}
                       save={(r) => rssService.updateMyFeedRules(rulesFeed.feedId, r)}
                       hideOptions={['hideDuplicateDescriptions']}
                       onClose={() => { setRulesFeed(null); onChanged(); }} />
      )}

      {removing && (
        <ConfirmDrawer
          title="Remove feed?"
          subtitle={removing.title}
          confirmLabel="Remove feed"
          danger
          busy={busy}
          onCancel={() => setRemoving(null)}
          onConfirm={() => { const f = removing; setRemoving(null); run(() => rssService.removeMyFeed(f.feedId)); }}>
          <p>“{removing.title}” will be removed from My feeds. Its rules will be deleted. This can't be undone.</p>
          {lastInTopic && <p className="confirm-warning">It is the only feed in “{removing.topic}”, so that section and its public links will be empty.</p>}
          <p className="manager-note">You can add the feed again later; it starts with default rules.</p>
        </ConfirmDrawer>
      )}

      {feeds.length > 0 ? (
        <>
        <table className="feed-table">
          <thead>
            <tr><th>Source</th><th>Topic</th><th>Status</th><th><span className="sr-only">Actions</span></th></tr>
          </thead>
          <tbody>
            {feeds.map((f, i) => (
              <tr key={f.feedId}>
                <td title={f.url}><a className="link" href={myFeedPath(f.feedId)}>{f.title}</a></td>
                <td>{f.topic}</td>
                <td>{f.lastError ? <span className="error" title={f.lastError}>Error</span> : 'Active'}</td>
                <td className="row-actions">
                  <button type="button" className="btn btn-icon" disabled={busy || i === 0}
                          aria-label={`Move ${f.title} up`} title="Move up" onClick={() => move(i, -1)}>↑</button>
                  <button type="button" className="btn btn-icon" disabled={busy || i === feeds.length - 1}
                          aria-label={`Move ${f.title} down`} title="Move down" onClick={() => move(i, 1)}>↓</button>
                  <button type="button" className="btn" disabled={busy}
                          onClick={() => setRulesFeed(f)}>
                    Rules
                  </button>
                  <button type="button" className="btn" disabled={busy}
                          aria-label={`Remove ${f.title}`}
                          onClick={() => setRemoving(f)}>
                    Remove
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        <p className="manager-note">Use ↑ and ↓ to set the order. Topics appear on My feeds in the order of their first feed.</p>
        </>
      ) : (
        <p className="empty">You haven't added any feeds yet.</p>
      )}

      {myTopics.length > 0 && (
        <section aria-labelledby="public-links-title">
          <h3 id="public-links-title" className="manager-title">Public feed links</h3>
          <p className="manager-note">
            Anyone with the link can read the filtered feed in any RSS reader.
          </p>
          <table className="feed-table">
            <thead>
              <tr><th>Topic</th><th><span className="sr-only">Actions</span></th></tr>
            </thead>
            <tbody>
              {myTopics.map((t) => (
                <TopicLinks key={t} topic={t} busy={busy} onError={setError} />
              ))}
            </tbody>
          </table>
        </section>
      )}
    </div>
  );
}
