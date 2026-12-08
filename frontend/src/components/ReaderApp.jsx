import { useCallback, useEffect, useRef, useState } from 'react';
import rssService from '../services/rssService';
import TopicSection, { ARTICLES_PER_SECTION } from './TopicSection';
import TopicPage from './TopicPage';
import MyFeedsManager from './MyFeedsManager';
import BrandLogo from './BrandLogo';
import OpenStoriesSwitch from './OpenStoriesSwitch';
import { currentRoute, homePath, myHomePath, onLocationChange } from '../router';
import { openConsentSettings } from '../analytics';
import { installScrollMemory, restoreScroll, takeSavedScroll } from '../scrollMemory';
import '../App.css';

/** The visitor's own feeds: the My feeds page (/my) and its topic and feed pages. */
export default function ReaderApp() {
  const [mySections, setMySections] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [route, setRoute] = useState(currentRoute);
  const [manageOpen, setManageOpen] = useState(false);
  const autoOpened = useRef(false);
  const scrollRestored = useRef(false);

  const isMyHome = route.kind === 'my-home';

  useEffect(() => onLocationChange(() => {
    setRoute(currentRoute());
    setManageOpen(false);
  }), []);

  useEffect(() => {
    // Removed features: drop their old values.
    localStorage.removeItem('rss.region');
    localStorage.removeItem('rss.followedTopics');
    localStorage.removeItem('rss.hiddenTopics');
  }, []);

  useEffect(() => {
    if (isMyHome) document.title = 'My feeds – RSS Feed Screen';
  }, [isMyHome]);

  useEffect(() => installScrollMemory(), []);

  // After the first successful load of the My feeds page, return to the saved scroll position.
  useEffect(() => {
    if (!isMyHome || loading || error || scrollRestored.current) return;
    scrollRestored.current = true;
    restoreScroll(takeSavedScroll());
  }, [isMyHome, loading, error, mySections]);

  const load = useCallback(async () => {
    try {
      const sections = await rssService.getMySections(ARTICLES_PER_SECTION);
      setMySections(sections);
      setError(null);
      if (!autoOpened.current) {
        autoOpened.current = true;
        if (sections.length === 0) setManageOpen(true);
      }
    } catch (e) {
      setMySections([]);
      setError(e.message);
    }
    setLoading(false);
  }, []);

  useEffect(() => {
    if (!isMyHome) return;
    setLoading(true);
    load();
  }, [isMyHome, load]);

  return (
    <div className="app">
      <header className="app-header">
        <h1 className="reader-brand"><BrandLogo href={homePath()} /></h1>
        <div className="app-actions">
          {isMyHome && (
            <button type="button" className="btn btn-primary" aria-expanded={manageOpen}
                    aria-controls="manage-feeds-panel" onClick={() => setManageOpen((o) => !o)}>
              Manage my feeds
            </button>
          )}
          <a className="btn" href={homePath()}>Create a feed</a>
          {!isMyHome && <a className="btn" href={myHomePath()}>My feeds</a>}
        </div>
      </header>

      {isMyHome ? (
        <>
          {error && <p className="error" role="alert">{error}</p>}
          {loading && <p className="empty">Loading…</p>}
          <main>
            {manageOpen && (
              <div id="manage-feeds-panel">
                <MyFeedsManager onChanged={load} onClose={() => setManageOpen(false)} />
              </div>
            )}
            <div className="my-feeds-head">
              <h2 className="manager-title">My feeds</h2>
              <OpenStoriesSwitch />
            </div>
            {mySections.map((section) => (
              <TopicSection
                key={`my:${section.topic}`}
                personal
                topic={section.topic}
                articles={section.articles}
                onRefresh={load}
              />
            ))}
            {!loading && !error && mySections.length === 0 && (
              <p className="empty">
                You haven't added any feeds yet. <a href={homePath()}>Create a feed</a>
              </p>
            )}
          </main>
        </>
      ) : (
        <main>
          <TopicPage key={`${route.kind}:${route.name}`} kind={route.kind} name={route.name} />
        </main>
      )}

      <footer className="app-footer">
        <p className="privacy-note">
          Privacy: no accounts and no ads. If you add your own feeds, an anonymous cookie remembers this browser
          so we can show them to you. Google Analytics cookies load only if you accept them. Your IP address is not
          saved; it is kept in memory for up to one hour only to limit abuse. Story images load from the
          publishers' sites and site icons from Google's icon service.
        </p>
        <button type="button" className="link" onClick={openConsentSettings}>Cookie settings</button>
      </footer>
    </div>
  );
}
