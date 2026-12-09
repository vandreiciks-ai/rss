import { useState } from 'react';
import { myFeedPath } from '../router';
import { useOpenStories } from '../linkTarget';
import { safeHttpUrl } from '../safeUrl';

function faviconUrl(domain) {
  return `https://www.google.com/s2/favicons?domain=${encodeURIComponent(domain)}&sz=64`;
}

function SourceBadge({ domain, name }) {
  const [failed, setFailed] = useState(false);
  if (domain && !failed) {
    return (
      <img
        className="source-icon"
        src={faviconUrl(domain)}
        alt=""
        width="16"
        height="16"
        loading="lazy"
        onError={() => setFailed(true)}
      />
    );
  }
  return (
    <span className="source-icon source-icon-letter" aria-hidden="true">
      {(name || '?').charAt(0).toUpperCase()}
    </span>
  );
}

/** "5m ago", "3h ago", "2d ago", then a date. */
function timeAgo(iso) {
  const then = new Date(iso);
  const minutes = Math.max(0, Math.round((Date.now() - then.getTime()) / 60000));
  if (minutes < 60) return `${minutes}m ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours}h ago`;
  const days = Math.round(hours / 24);
  if (days < 7) return `${days}d ago`;
  return then.toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
}

/**
 * Card with the image on top, title below and the source (favicon + name) at the bottom.
 * The title link stretches over the whole card (opens the article); for a personal card the
 * source is a separate link to that feed's private page. Links cannot be nested, hence this layout.
 * Without `personal` there is no source page, so the source is plain text.
 */
export default function ArticleCard({ article, showTime = false, showTopic = false, personal = false }) {
  const openStories = useOpenStories();
  const link = safeHttpUrl(article.link);
  const image = safeHttpUrl(article.imageUrl);
  const sourceContent = (
    <>
      <SourceBadge domain={article.sourceDomain} name={article.sourceName} />
      <span className="source-name">{article.sourceName}</span>
    </>
  );
  return (
    <article className="card">
      {image ? (
        <img
          className="card-image"
          src={image}
          alt=""
          loading="lazy"
          referrerPolicy="no-referrer"
          onError={(e) => { e.currentTarget.style.visibility = 'hidden'; }}
        />
      ) : (
        <div className="card-image card-image-empty" aria-hidden="true" />
      )}
      <div className="card-body">
        <h3 className="card-title">
          <a className="card-link" href={link || undefined}
             target={link && openStories === 'new' ? '_blank' : undefined} rel="noopener noreferrer">
            {article.title}
          </a>
        </h3>
        <div className="card-source">
          {personal ? (
            <a className="source-link" href={myFeedPath(article.feedId)}
               title={`More from ${article.sourceName}`}>
              {sourceContent}
            </a>
          ) : (
            <span className="source-link">{sourceContent}</span>
          )}
          {showTopic && article.topic && <span className="source-time">· {article.topic}</span>}
          {showTime && article.publishedAt && (
            <time className="source-time" dateTime={article.publishedAt} title={new Date(article.publishedAt).toLocaleString()}>
              · {timeAgo(article.publishedAt)}
            </time>
          )}
        </div>
      </div>
    </article>
  );
}
