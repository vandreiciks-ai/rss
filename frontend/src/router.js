/**
 * Real URLs (no "#") so search engines can index topic and source pages.
 * BASE is the app's path, e.g. "/rss/" (set by `base` in vite.config.js).
 *
 *   /rss/                      landing page (feed generator)
 *   /rss/faq                   frequently asked questions
 *   /rss/my                    visitor's own feeds page (private, not in the sitemap)
 *   /rss/my/topic/Football     visitor's own topic (private, not in the sitemap)
 *   /rss/my/feed/42            visitor's own feed  (private, not in the sitemap)
 */
export const BASE = import.meta.env.BASE_URL.endsWith('/') ? import.meta.env.BASE_URL : `${import.meta.env.BASE_URL}/`;

const CHANGE_EVENT = 'app:locationchange';

export const homePath = () => BASE;
export const faqPath = () => `${BASE}faq`;
export const myHomePath = () => `${BASE}my`;
export const myTopicPath = (name) => `${BASE}my/topic/${encodeURIComponent(name)}`;
export const myFeedPath = (feedId) => `${BASE}my/feed/${feedId}`;

/**
 * Current page as { kind, name? }. kind is 'landing' (bare BASE), 'my-home' (/my),
 * 'faq' (/faq), 'my-topic' | 'my-feed' with a name, or 'legacy' for every removed or unknown path
 * (/reader, /topic/..., /source/...); App redirects 'legacy' to the My feeds page.
 */
export function currentRoute() {
  const rest = window.location.pathname.startsWith(BASE) ? window.location.pathname.slice(BASE.length) : '';
  if (rest === '') return { kind: 'landing' };
  if (rest === 'faq' || rest === 'faq/') return { kind: 'faq' };
  if (/^(?:reader\/)?my\/?$/.test(rest)) return { kind: 'my-home' };
  const match = rest.match(/^(?:reader\/)?(my\/topic|my\/feed)\/(.+?)\/?$/);
  if (!match) return { kind: 'legacy' };
  try {
    return { kind: match[1].replace('/', '-'), name: decodeURIComponent(match[2]) };
  } catch {
    return { kind: 'legacy' };
  }
}

/** Old links used "#/topic/Music"; turn them into "/rss/topic/Music" without reloading. */
export function upgradeLegacyHash() {
  if (window.location.hash.startsWith('#/')) {
    window.history.replaceState(null, '', `${BASE}${window.location.hash.slice(2)}`);
  }
  // Old bookmarks "/?region=xx" pointed at the news home; regions and the news are gone, so go to My feeds.
  const { pathname, search } = window.location;
  if (pathname === BASE && new URLSearchParams(search).has('region')) {
    window.history.replaceState(null, '', myHomePath());
  }
}

export function navigate(url) {
  window.history.pushState(null, '', url);
  window.dispatchEvent(new Event(CHANGE_EVENT));
}

/** Calls listener on back/forward and on navigate(); returns an unsubscribe function. */
export function onLocationChange(listener) {
  window.addEventListener('popstate', listener);
  window.addEventListener(CHANGE_EVENT, listener);
  return () => {
    window.removeEventListener('popstate', listener);
    window.removeEventListener(CHANGE_EVENT, listener);
  };
}

/**
 * Plain <a href="/rss/..."> links navigate inside the app without a full page load.
 * Links that open a new tab, use modifier keys, or point outside the app behave normally.
 */
export function interceptLinks() {
  const onClick = (e) => {
    if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
    const a = e.target.closest('a[href]');
    if (!a || a.target || a.hasAttribute('download')) return;
    const url = new URL(a.href, window.location.href);
    if (url.origin !== window.location.origin || !url.pathname.startsWith(BASE)) return;
    // In-page anchors (#create, #faq) are left to the browser.
    if (url.hash && url.pathname === window.location.pathname && url.search === window.location.search) return;
    if (/^api\/|\.xml$|\.txt$/.test(url.pathname.slice(BASE.length))) return;
    e.preventDefault();
    if (url.href !== window.location.href) navigate(url.pathname + url.search + url.hash);
    window.scrollTo(0, 0);
    // Cross-page anchors such as /#create: the target renders after navigate(), so look for it on the next tick.
    if (url.hash.length > 1) {
      const id = decodeURIComponent(url.hash.slice(1));
      setTimeout(() => document.getElementById(id)?.scrollIntoView(), 0);
    }
  };
  document.addEventListener('click', onClick);
  return () => document.removeEventListener('click', onClick);
}
