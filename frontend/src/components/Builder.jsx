import { useEffect, useState } from 'react';
import generateService from '../services/generateService';
import rssService, { FEED_LIMIT_CODE, FEED_LIMIT_NOTE } from '../services/rssService';
import FeedRulesForm from './FeedRulesForm';
import LinkRow from './LinkRow';

const MAX_SOURCES = 10;
const NOT_FOUND = "We couldn't find a feed on that page. Try the site's homepage, or paste the feed address if you know it.";

/** Source input: resolves text to a feed URL; "choose" results are listed to pick from. */
function SourceInput({ id, label, disabled, onAdd }) {
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [choices, setChoices] = useState(null);
  const [title, setTitle] = useState(null);

  const add = async (feedUrl, name) => {
    await onAdd({ url: feedUrl, title: name });
    setText('');
    setChoices(null);
  };

  const run = async (action) => {
    setBusy(true);
    setError(null);
    try {
      await action();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };

  const submit = (e) => {
    e.preventDefault();
    const value = text.trim();
    if (!value) return;
    run(async () => {
      setChoices(null);
      const res = await generateService.resolve(value);
      if (res.status === 'resolved') {
        await add(res.feedUrl, res.title);
      } else if (res.status === 'choose') {
        setTitle(res.title);
        setChoices(res.choices || []);
      } else {
        setError(NOT_FOUND);
      }
    });
  };

  return (
    <div className="builder-source-input">
      <form className="generator-row" onSubmit={submit} aria-busy={busy}>
        <label className="generator-label" htmlFor={id}>{label}</label>
        <input id={id} className="generator-input" type="text" maxLength={500} value={text}
               disabled={busy || disabled} placeholder="Website, feed URL or YouTube channel"
               onChange={(e) => setText(e.target.value)} />
        <button type="submit" className="btn" disabled={busy || disabled || !text.trim()}>
          {busy ? 'Adding…' : 'Add source'}
        </button>
      </form>
      {error && <p className="error" role="alert">{error}</p>}
      {choices && choices.length > 0 && (
        <div className="generator-choices">
          <p className="manager-note">We found several feeds. Pick one:</p>
          <ul>
            {choices.map((c) => (
              <li key={c.feedUrl}>
                <button type="button" className="btn" disabled={busy}
                        onClick={() => run(() => add(c.feedUrl, c.title || title))}>
                  {c.title || c.feedUrl}{c.type ? ` (${c.type})` : ''}
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}

/** Combines several sources under one topic with one shared public link. */
export default function Builder() {
  const [name, setName] = useState('');
  const [sources, setSources] = useState([]); // { url, title } before creation
  const [creating, setCreating] = useState(false);
  const [failures, setFailures] = useState([]);
  const [topic, setTopic] = useState(null);
  const [feeds, setFeeds] = useState([]); // created: MyFeedDto[]
  const [links, setLinks] = useState(null);
  const [linksError, setLinksError] = useState(null);
  const [actionError, setActionError] = useState(null);
  const [rulesFor, setRulesFor] = useState(null);
  const [plan, setPlan] = useState(null);

  const refreshPlan = () => rssService.getPlan().then(setPlan).catch(() => {});
  useEffect(() => { refreshPlan(); }, []);
  // Free slots left; unknown plan means no extra limit beyond MAX_SOURCES.
  const remaining = plan ? Math.max(0, plan.maxFeeds - plan.usedFeeds) : Infinity;
  const isFull = remaining <= 0;
  const planText = plan ? `${plan.usedFeeds} of ${plan.maxFeeds} free feeds used` : null;
  const limitMessage = (n) => (n <= 0 ? FEED_LIMIT_NOTE
    : `You can add ${n} more ${n === 1 ? 'feed' : 'feeds'} on the free plan. Remove a source or a feed to continue.`);

  useEffect(() => {
    if (!topic) return undefined;
    let cancelled = false;
    setLinks(null);
    setLinksError(null);
    rssService.getTopicLinks(topic)
      .then((l) => { if (!cancelled) setLinks(l); })
      .catch((e) => { if (!cancelled) setLinksError(e.message); });
    return () => { cancelled = true; };
  }, [topic]);

  const addLocal = async ({ url, title }) => {
    if (sources.length >= MAX_SOURCES) throw new Error(`A combined feed can have at most ${MAX_SOURCES} sources.`);
    if (sources.length >= remaining) throw new Error(limitMessage(remaining));
    if (sources.some((s) => s.url === url)) throw new Error('That source is already in the list.');
    setSources((prev) => [...prev, { url, title }]);
  };

  const create = async () => {
    setCreating(true);
    setFailures([]);
    const failed = [];
    const created = [];
    let t = null;
    try {
      const first = await generateService.createFeed(sources[0].url, name.trim());
      t = first.topic;
      created.push(first);
    } catch (e) {
      failed.push({ source: sources[0], message: e.code === FEED_LIMIT_CODE ? FEED_LIMIT_NOTE : e.message });
    }
    if (t) {
      for (const s of sources.slice(1)) {
        try {
          created.push(await rssService.addMyFeed({ url: s.url, title: null, topic: t }));
        } catch (e) {
          failed.push({ source: s, message: e.code === FEED_LIMIT_CODE ? FEED_LIMIT_NOTE : e.message });
        }
      }
    }
    refreshPlan();
    setFailures(failed);
    if (t) {
      setFeeds(created);
      setTopic(t);
    }
    setCreating(false);
  };

  const addCreated = async ({ url }) => {
    if (feeds.length >= MAX_SOURCES) throw new Error(`A combined feed can have at most ${MAX_SOURCES} sources.`);
    if (isFull) throw new Error(FEED_LIMIT_NOTE);
    try {
      const feed = await rssService.addMyFeed({ url, title: null, topic });
      setFeeds((prev) => [...prev, feed]);
    } catch (e) {
      if (e.code === FEED_LIMIT_CODE) throw new Error(FEED_LIMIT_NOTE);
      throw e;
    } finally {
      refreshPlan();
    }
  };

  const removeCreated = async (feed) => {
    setActionError(null);
    try {
      await rssService.removeMyFeed(feed.feedId);
      setFeeds((prev) => prev.filter((f) => f.feedId !== feed.feedId));
      refreshPlan();
    } catch (e) {
      setActionError(e.message);
    }
  };

  const reset = () => {
    setName('');
    setSources([]);
    setFailures([]);
    setTopic(null);
    setFeeds([]);
    setLinks(null);
    setLinksError(null);
    setActionError(null);
    setRulesFor(null);
  };

  if (topic) {
    return (
      <section className="builder" aria-labelledby="builder-title">
        <h2 id="builder-title" className="manager-title">{topic}</h2>
        <p className="result-feed-saved" role="status">Saved to My feeds</p>

        {failures.length > 0 && (
          <div role="alert" className="error">
            <p>Some sources could not be added:</p>
            <ul>
              {failures.map((f) => (
                <li key={f.source.url}>{f.source.title || f.source.url}: {f.message}</li>
              ))}
            </ul>
          </div>
        )}

        <div className="result-feed-links">
          {links && (
            <>
              <LinkRow label="RSS" topic={topic} value={links.rssUrl} />
              <LinkRow label="Atom" topic={topic} value={links.atomUrl} />
              <LinkRow label="JSON Feed" topic={topic} value={links.jsonUrl} />
            </>
          )}
          {!links && !linksError && <p className="manager-note">Loading links…</p>}
          {linksError && <p className="error" role="alert">{linksError}</p>}
          <p className="manager-note">Anyone with these links can read this combined feed in any RSS reader.</p>
        </div>

        <h3 className="manager-title">Sources</h3>
        {actionError && <p className="error" role="alert">{actionError}</p>}
        <ul className="builder-sources">
          {feeds.map((f) => (
            <li key={f.feedId}>
              <span className="builder-source-title">{f.title || f.url}</span>
              <span className="builder-source-url">{f.url}</span>
              <button type="button" className="btn" onClick={() => setRulesFor(f)}>Filters</button>
              <button type="button" className="btn" onClick={() => removeCreated(f)}>Remove</button>
            </li>
          ))}
        </ul>
        {feeds.length === 0 && <p className="empty">No sources left. Add one below.</p>}

        <SourceInput id="builder-add-source" label="Add another source"
                     disabled={feeds.length >= MAX_SOURCES || isFull} onAdd={addCreated} />
        {planText && <p className="plan-usage-inline">{planText}</p>}
        {isFull && <p className="plan-usage-note" role="status">{FEED_LIMIT_NOTE}</p>}

        <div className="result-feed-actions">
          <button type="button" className="btn" onClick={reset}>Start over</button>
        </div>

        {rulesFor && (
          <FeedRulesForm key={rulesFor.feedId} title={rulesFor.title || rulesFor.url}
                         load={() => rssService.getMyFeedRules(rulesFor.feedId)}
                         save={(r) => rssService.updateMyFeedRules(rulesFor.feedId, r)}
                         hideOptions={['hideDuplicateDescriptions']}
                         onClose={() => setRulesFor(null)} />
        )}
      </section>
    );
  }

  return (
    <section className="builder" aria-labelledby="builder-title">
      <h2 id="builder-title" className="manager-title">Build a combined feed</h2>
      <div className="generator-form">
        <label className="generator-label" htmlFor="builder-name">Feed name</label>
        <input id="builder-name" className="generator-input" type="text" maxLength={100}
               required value={name} disabled={creating} onChange={(e) => setName(e.target.value)} />
      </div>

      <SourceInput id="builder-source" label="Source"
                   disabled={creating || sources.length >= MAX_SOURCES || sources.length >= remaining}
                   onAdd={addLocal} />
      {sources.length >= MAX_SOURCES && (
        <p className="manager-note" role="status">You have reached the limit of {MAX_SOURCES} sources.</p>
      )}
      {sources.length < MAX_SOURCES && sources.length >= remaining && (
        <p className="plan-usage-note" role="status">{limitMessage(remaining)}</p>
      )}

      <ul className="builder-sources" aria-label="Sources">
        {sources.map((s) => (
          <li key={s.url}>
            <span className="builder-source-title">{s.title || s.url}</span>
            <span className="builder-source-url">{s.url}</span>
            <button type="button" className="btn" disabled={creating}
                    onClick={() => setSources((prev) => prev.filter((x) => x.url !== s.url))}>
              Remove
            </button>
          </li>
        ))}
      </ul>

      {failures.length > 0 && (
        <div role="alert" className="error">
          <p>The combined feed could not be created:</p>
          <ul>
            {failures.map((f) => <li key={f.source.url}>{f.source.title || f.source.url}: {f.message}</li>)}
          </ul>
        </div>
      )}

      <button type="button" className="btn btn-primary"
              disabled={creating || isFull || sources.length > remaining || !name.trim() || sources.length === 0}
              onClick={create}>
        {creating ? 'Creating…' : 'Create combined feed'}
      </button>
      {planText && <p className="plan-usage-inline">{planText}</p>}
    </section>
  );
}
