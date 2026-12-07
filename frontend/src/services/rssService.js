import axios from 'axios';

// "/rss/api" locally, "/api" when the site is served at the root (Render). Proxied to :8080 in development.
export const API_BASE_URL = `${import.meta.env.BASE_URL.replace(/\/$/, '')}/api`;

// Admin sign-in: the token is kept for this browser tab only (sessionStorage) and sent with every request.
const ADMIN_TOKEN_KEY = 'rss.adminToken';

axios.interceptors.request.use((config) => {
  const token = sessionStorage.getItem(ADMIN_TOKEN_KEY);
  if (token) config.headers['X-Admin-Token'] = token;
  return config;
});

export function setAdminToken(token) {
  if (token) sessionStorage.setItem(ADMIN_TOKEN_KEY, token);
  else sessionStorage.removeItem(ADMIN_TOKEN_KEY);
}

export function hasAdminToken() {
  return Boolean(sessionStorage.getItem(ADMIN_TOKEN_KEY));
}

function handleError(error) {
  // Backend errors look like { ok: false, error: "..." } (same shape as the RSS API).
  const message = error.response?.data?.error || error.message || 'Request failed';
  const err = new Error(message);
  const data = error.response?.data;
  if (data?.code) err.code = data.code;
  if (data?.limit != null) err.limit = data.limit;
  return err;
}

export const FEED_LIMIT_CODE = 'feed_limit';
export const FEED_LIMIT_NOTE = "You've reached the free limit. Remove a feed to add another. More feeds are coming with a paid plan.";

export async function request(promise) {
  try {
    const response = await promise;
    return response.data;
  } catch (error) {
    throw handleError(error);
  }
}

const rssService = {
  getSections(limit = 6) {
    return request(axios.get(`${API_BASE_URL}/sections`, { params: { limit } }));
  },

  /** Home page: every topic in a fixed server order. Returns { sections }. */
  getHome(limit = 8) {
    return request(axios.get(`${API_BASE_URL}/home`, { params: { limit } }));
  },

  /** filter is { topic } (all sources in a topic) or { source } (one source, all topics). Newest first. */
  getArticles(filter, page = 0, limit = 24) {
    return request(axios.get(`${API_BASE_URL}/articles`, { params: { ...filter, page, limit } }));
  },

  getFeeds() {
    return request(axios.get(`${API_BASE_URL}/feeds`));
  },

  addFeed({ url, title, topic }) {
    return request(axios.post(`${API_BASE_URL}/feeds`, { url, title, topic }));
  },

  detectFeeds(url) {
    return request(axios.get(`${API_BASE_URL}/feeds/detect`, { params: { url } }));
  },

  deleteFeed(id) {
    return request(axios.delete(`${API_BASE_URL}/feeds/${id}`));
  },

  setFeedEnabled(id, enabled) {
    return request(axios.patch(`${API_BASE_URL}/feeds/${id}`, { enabled }));
  },

  /** Feed_Rules of a main feed (admin only; token sent by the interceptor). */
  getFeedRules(id) {
    return request(axios.get(`${API_BASE_URL}/feeds/${id}/rules`));
  },

  updateFeedRules(id, rules) {
    return request(axios.put(`${API_BASE_URL}/feeds/${id}/rules`, rules));
  },

  refreshAll() {
    return request(axios.post(`${API_BASE_URL}/feeds/refresh`));
  },

  /** { admin: true } when this browser may change the main feeds. */
  getAdminStatus() {
    return request(axios.get(`${API_BASE_URL}/admin/status`));
  },

  // ---- The visitor's own feeds. Identified by an anonymous cookie the server sets; no login. ----

  getMySections(limit = 8) {
    return request(axios.get(`${API_BASE_URL}/me/sections`, { params: { limit } }));
  },

  /** filter is { topic } (one of my topics), { feedId } (one of my feeds) or {} (all). Newest first. */
  getMyArticles(filter, page = 0, limit = 24) {
    return request(axios.get(`${API_BASE_URL}/me/articles`, { params: { ...filter, page, limit } }));
  },

  /** { plan, maxFeeds, usedFeeds } for this visitor. */
  getPlan() {
    return request(axios.get(`${API_BASE_URL}/me/plan`));
  },

  getMyFeeds() {
    return request(axios.get(`${API_BASE_URL}/me/feeds`));
  },

  addMyFeed({ url, title, topic }) {
    return request(axios.post(`${API_BASE_URL}/me/feeds`, { url, title, topic }));
  },

  removeMyFeed(feedId) {
    return request(axios.delete(`${API_BASE_URL}/me/feeds/${feedId}`));
  },

  /** Feed_Rules of one of the visitor's own feeds. */
  getMyFeedRules(feedId) {
    return request(axios.get(`${API_BASE_URL}/me/feeds/${feedId}/rules`));
  },

  updateMyFeedRules(feedId, rules) {
    return request(axios.put(`${API_BASE_URL}/me/feeds/${feedId}/rules`, rules));
  },

  /** Saves the order of my feeds. Returns my feeds in the new order. */
  reorderMyFeeds(feedIds) {
    return request(axios.put(`${API_BASE_URL}/me/feeds/order`, { feedIds }));
  },

  /** Output links of one of my topics: { topic, rssUrl, atomUrl, jsonUrl }. */
  getTopicLinks(topic) {
    return request(axios.get(`${API_BASE_URL}/me/topics/${encodeURIComponent(topic)}/links`));
  },

  /** Issues a new token for the topic; the old links stop working. Same shape as getTopicLinks. */
  regenerateTopicLinks(topic) {
    return request(axios.post(`${API_BASE_URL}/me/topics/${encodeURIComponent(topic)}/links/regenerate`));
  },
};

export default rssService;
