// Remembers the scroll position of a page when the visitor leaves it through an article link,
// so the browser Back button returns to the same place.

function key() {
  return 'rss.scroll:' + location.pathname + location.search;
}

export function rememberScroll() {
  try {
    sessionStorage.setItem(key(), String(window.scrollY));
  } catch { /* storage unavailable */ }
}

/** Returns the saved scroll position for the current URL (and forgets it), or null. */
export function takeSavedScroll() {
  try {
    const raw = sessionStorage.getItem(key());
    if (raw === null) return null;
    sessionStorage.removeItem(key());
    const y = Number(raw);
    return Number.isFinite(y) ? y : null;
  } catch {
    return null;
  }
}

export function restoreScroll(y) {
  if (typeof y === 'number') {
    requestAnimationFrame(() => window.scrollTo(0, y));
  }
}

export function installScrollMemory() {
  const onClick = (e) => {
    const target = e.target;
    if (target && target.closest && target.closest('a.card-link')) rememberScroll();
  };
  const previous = 'scrollRestoration' in history ? history.scrollRestoration : null;
  if (previous !== null) history.scrollRestoration = 'manual';
  window.addEventListener('pagehide', rememberScroll);
  document.addEventListener('click', onClick, true);
  return () => {
    window.removeEventListener('pagehide', rememberScroll);
    document.removeEventListener('click', onClick, true);
    if (previous !== null) history.scrollRestoration = previous;
  };
}
