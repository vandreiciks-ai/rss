import axios from 'axios';
import { API_BASE_URL, request } from './rssService';

const generateService = {
  /** Turns any input into a feed. Returns { status, feedUrl, title, kind, choices }. */
  resolve(input, region) {
    return request(
      axios.post(`${API_BASE_URL}/generate/resolve`, {
        input,
        country: region?.country,
        lang: region?.lang,
      })
    );
  },

  /** Returns { title, siteUrl, items } for a feed URL, before saving. */
  preview(feedUrl) {
    return request(axios.get(`${API_BASE_URL}/generate/preview`, { params: { feedUrl } }));
  },

  /** Saves the feed under a topic. Returns a MyFeedDto. */
  createFeed(feedUrl, topic) {
    return request(axios.post(`${API_BASE_URL}/generate/feeds`, { feedUrl, topic }));
  },

  /** Returns { categories, entries }. */
  getCatalog() {
    return request(axios.get(`${API_BASE_URL}/catalog`));
  },
};

export default generateService;
