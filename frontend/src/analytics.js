/** Google tag loading, gated by the visitor's consent. Nothing loads before 'granted'. */
const TAG_ID = 'G-2RM63WTLYM';
const KEY = 'rss_analytics_consent';

let loaded = false;

export function getConsent() {
  try {
    const value = window.localStorage.getItem(KEY);
    return value === 'granted' || value === 'denied' ? value : null;
  } catch {
    return null;
  }
}

function deleteAnalyticsCookies() {
  const host = window.location.hostname;
  const domains = [host, '.' + host.replace(/^www\./, '')];
  document.cookie.split(';').forEach((raw) => {
    const name = raw.split('=')[0].trim();
    if (!name.startsWith('_ga')) return;
    domains.forEach((domain) => {
      document.cookie = `${name}=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/; domain=${domain}`;
    });
    document.cookie = `${name}=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/`;
  });
}

export function loadAnalytics() {
  if (loaded) return;
  if (!import.meta.env.PROD) return;
  const host = window.location.hostname;
  if (host === 'localhost' || host === '127.0.0.1') return;
  loaded = true;

  window.dataLayer = window.dataLayer || [];
  function gtag() {
    window.dataLayer.push(arguments); // eslint-disable-line prefer-rest-params
  }
  gtag('consent', 'default', {
    analytics_storage: 'granted',
    ad_storage: 'denied',
    ad_user_data: 'denied',
    ad_personalization: 'denied',
  });
  gtag('js', new Date());
  gtag('config', TAG_ID);

  const script = document.createElement('script');
  script.async = true;
  script.src = `https://www.googletagmanager.com/gtag/js?id=${TAG_ID}`;
  document.head.appendChild(script);
}

export function setConsent(value) {
  const previous = getConsent();
  try {
    window.localStorage.setItem(KEY, value);
  } catch {
    // Storage unavailable: the choice applies to this page view only.
  }
  if (value === 'granted') {
    loadAnalytics();
  } else if (value === 'denied' && (loaded || previous === 'granted')) {
    deleteAnalyticsCookies();
    window.location.reload();
  }
}

export function initAnalytics() {
  if (getConsent() === 'granted') loadAnalytics();
}

export function openConsentSettings() {
  window.dispatchEvent(new Event('rss:consent-open'));
}
