import { useEffect, useState } from 'react';
import { getConsent, setConsent } from '../analytics';

/** Cookie consent bar. Shown until the visitor chooses, and again when "Cookie settings" is clicked. */
export default function ConsentBanner() {
  const [visible, setVisible] = useState(() => getConsent() === null);

  useEffect(() => {
    const open = () => setVisible(true);
    window.addEventListener('rss:consent-open', open);
    return () => window.removeEventListener('rss:consent-open', open);
  }, []);

  if (!visible) return null;

  const choose = (value) => {
    setVisible(false);
    setConsent(value);
  };

  return (
    <div className="consent-banner" role="region" aria-label="Cookie consent">
      <span>We use Google Analytics cookies to see how the site is used. They load only if you accept.</span>
      <div className="consent-actions">
        <button type="button" className="btn btn-primary" onClick={() => choose('granted')}>Accept</button>
        <button type="button" className="btn" onClick={() => choose('denied')}>Decline</button>
      </div>
    </div>
  );
}
