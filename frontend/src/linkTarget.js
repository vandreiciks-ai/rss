import { useEffect, useState } from 'react';

const KEY = 'rss.openStories'; // 'new' (default) or 'same'
const EVENT = 'rss:open-stories-change';

export function getOpenStories() {
  try {
    return localStorage.getItem(KEY) === 'same' ? 'same' : 'new';
  } catch {
    return 'new';
  }
}

export function setOpenStories(value) {
  try {
    localStorage.setItem(KEY, value === 'same' ? 'same' : 'new');
  } catch {
    // storage unavailable: the choice just won't persist
  }
  window.dispatchEvent(new Event(EVENT));
}

/** Current "open stories" choice; updates when it changes here or in another tab. */
export function useOpenStories() {
  const [value, setValue] = useState(getOpenStories);
  useEffect(() => {
    const update = () => setValue(getOpenStories());
    window.addEventListener(EVENT, update);
    window.addEventListener('storage', update);
    update();
    return () => {
      window.removeEventListener(EVENT, update);
      window.removeEventListener('storage', update);
    };
  }, []);
  return value;
}
