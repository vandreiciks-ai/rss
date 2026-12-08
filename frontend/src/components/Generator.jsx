import { useEffect, useRef, useState } from 'react';
import generateService from '../services/generateService';
import rssService, { FEED_LIMIT_CODE, FEED_LIMIT_NOTE } from '../services/rssService';
import ResultFeed from './ResultFeed';

const NOT_FOUND = "We couldn't find a feed on that page. Try the site's homepage, or paste the feed address if you know it.";

/** One input that turns a site, feed or channel into a saved feed. */
export default function Generator({ initialInput = '', prefillSeq = 0, onCreated }) {
  const [input, setInput] = useState(initialInput);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [choices, setChoices] = useState(null);
  const [title, setTitle] = useState(null);
  const [created, setCreated] = useState(null);
  const [plan, setPlan] = useState(null);
  const inputRef = useRef(null);

  const refreshPlan = () => rssService.getPlan().then(setPlan).catch(() => {});
  useEffect(() => { refreshPlan(); }, []);
  const isFull = Boolean(plan) && plan.usedFeeds >= plan.maxFeeds;

  // Every catalog pick bumps prefillSeq, so the same value can be applied again and '' clears the box.
  useEffect(() => {
    if (!prefillSeq) return undefined;
    setInput(initialInput);
    setCreated(null);
    setChoices(null);
    setError(null);
    // The input may only mount after the state above renders, so focus on the next tick.
    const timer = setTimeout(() => {
      const el = inputRef.current;
      if (!el) return;
      el.focus({ preventScroll: true });
      const end = el.value.length;
      el.setSelectionRange(end, end);
    }, 0);
    return () => clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [prefillSeq]);

  const create = async (feedUrl, name) => {
    const feed = await generateService.createFeed(feedUrl, name);
    setCreated(feed);
    setChoices(null);
    refreshPlan();
    onCreated?.(feed);
  };

  const run = async (action) => {
    setBusy(true);
    setError(null);
    try {
      await action();
    } catch (e) {
      if (e.code === FEED_LIMIT_CODE) {
        setError(FEED_LIMIT_NOTE);
        setChoices(null);
        refreshPlan();
      } else {
        setError(e.message);
      }
    } finally {
      setBusy(false);
    }
  };

  const submit = (e) => {
    e.preventDefault();
    const text = input.trim();
    if (!text) return;
    run(async () => {
      setChoices(null);
      const res = await generateService.resolve(text);
      if (res.status === 'resolved') {
        await create(res.feedUrl, res.title);
      } else if (res.status === 'choose') {
        setTitle(res.title);
        setChoices(res.choices || []);
      } else {
        setError(NOT_FOUND);
      }
    });
  };

  const reset = () => {
    setCreated(null);
    setChoices(null);
    setError(null);
    setInput('');
  };

  if (created) return <ResultFeed feed={created} onReset={reset} />;

  return (
    <div className="generator">
      <form className="generator-form" onSubmit={submit} aria-busy={busy}>
        <label className="generator-label" htmlFor="generator-input">Website, feed, YouTube or Telegram channel</label>
        <div className="generator-row">
          <input id="generator-input" ref={inputRef} className="generator-input" type="text"
                 maxLength={500} value={input} disabled={busy}
                 placeholder="Paste a website, feed URL, YouTube or Telegram channel"
                 aria-describedby="generator-help"
                 onChange={(e) => setInput(e.target.value)} />
          <button type="submit" className="btn btn-primary" disabled={busy || isFull || !input.trim()}>
            {busy ? 'Creating…' : 'Create feed'}
          </button>
        </div>
        {plan && (
          <p className="plan-usage-inline">{plan.usedFeeds} of {plan.maxFeeds} free feeds used</p>
        )}
        {isFull && <p className="plan-usage-note" role="status">{FEED_LIMIT_NOTE}</p>}
        <p id="generator-help" className="manager-note">
          Examples: bbc.co.uk, theverge.com, youtube.com/@NASA, t.me/telegram
        </p>
      </form>

      {error && <p className="error" role="alert">{error}</p>}

      {choices && choices.length > 0 && (
        <div className="generator-choices">
          <p className="manager-note">We found several feeds. Pick one:</p>
          <ul>
            {choices.map((c) => (
              <li key={c.feedUrl}>
                <button type="button" className="btn" disabled={busy}
                        onClick={() => run(() => create(c.feedUrl, c.title || title))}>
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
