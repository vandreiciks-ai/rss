function FeedIcon() {
  return (
    <svg className="landing-logo-icon" width="28" height="28" viewBox="0 0 28 28" aria-hidden="true" focusable="false">
      <rect width="28" height="28" rx="7" fill="#0060df" />
      <circle cx="9" cy="19" r="2.4" fill="#fff" />
      <path d="M7 12.5a8.5 8.5 0 0 1 8.5 8.5" fill="none" stroke="#fff" strokeWidth="2.4" strokeLinecap="round" />
      <path d="M7 7.5A13.5 13.5 0 0 1 20.5 21" fill="none" stroke="#fff" strokeWidth="2.4" strokeLinecap="round" />
    </svg>
  );
}

/** Site logo and name. Links to `href` (the landing page); `onClick` is optional. */
export default function BrandLogo({ href, onClick }) {
  return (
    <a className="landing-brand" href={href} onClick={onClick}>
      <FeedIcon />
      <span>RSS Feed Screen</span>
    </a>
  );
}
