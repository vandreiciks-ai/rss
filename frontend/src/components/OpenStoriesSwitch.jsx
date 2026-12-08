import { useId, useRef } from 'react';
import { setOpenStories, useOpenStories } from '../linkTarget';

/** Compact radio-style switch: open stories in a new tab or in the same tab. */
export default function OpenStoriesSwitch() {
  const value = useOpenStories();
  const labelId = useId();
  const refs = useRef({});

  const choose = (next) => {
    setOpenStories(next);
    refs.current[next]?.focus();
  };

  const onKeyDown = (e) => {
    if (e.key === 'ArrowLeft' || e.key === 'ArrowUp') {
      e.preventDefault();
      choose('new');
    } else if (e.key === 'ArrowRight' || e.key === 'ArrowDown') {
      e.preventDefault();
      choose('same');
    }
  };

  return (
    <div className="open-stories" role="radiogroup" aria-labelledby={labelId} onKeyDown={onKeyDown}>
      <span className="open-stories-label" id={labelId}>Open stories</span>
      <button type="button" role="radio" aria-checked={value === 'new'}
              ref={(el) => { refs.current.new = el; }}
              tabIndex={value === 'new' ? 0 : -1}
              className={`seg ${value === 'new' ? 'seg-on' : ''}`}
              onClick={() => setOpenStories('new')}>New tab</button>
      <button type="button" role="radio" aria-checked={value === 'same'}
              ref={(el) => { refs.current.same = el; }}
              tabIndex={value === 'same' ? 0 : -1}
              className={`seg ${value === 'same' ? 'seg-on' : ''}`}
              onClick={() => setOpenStories('same')}>Same tab</button>
    </div>
  );
}
