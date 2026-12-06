import { FEED_LIMIT_NOTE } from '../services/rssService';

/** Shows how many of the free plan's feeds are used. `plan` is { plan, maxFeeds, usedFeeds } or null. */
export default function PlanUsage({ plan }) {
  if (!plan) return null;
  const { maxFeeds: max, usedFeeds: used } = plan;
  const full = used >= max;
  return (
    <div className="plan-usage">
      <p className="plan-usage-text">{used} of {max} feeds used · Free plan</p>
      <meter className="plan-usage-bar" min={0} max={max} value={Math.min(used, max)}
             aria-label={`${used} of ${max} feeds used`} />
      {full && <p className="plan-usage-note" role="status">{FEED_LIMIT_NOTE}</p>}
    </div>
  );
}
