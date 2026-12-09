/** Returns the trimmed URL if it is http(s), otherwise null (blocks javascript:, data:, etc.). */
export function safeHttpUrl(url) {
  if (typeof url !== 'string') return null;
  const t = url.trim();
  return /^https?:\/\//i.test(t) ? t : null;
}
