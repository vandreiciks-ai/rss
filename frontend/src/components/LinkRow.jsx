import { useRef, useState } from 'react';

function LinkRow({ label, topic, value }) {
  const [copied, setCopied] = useState(false);
  const inputRef = useRef(null);

  const suffix = topic ? ` for ${topic}` : '';

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(value);
    } catch {
      inputRef.current?.select();
    }
    setCopied(true);
    setTimeout(() => setCopied(false), 1500);
  };

  return (
    <div className="link-row">
      <input ref={inputRef} type="text" readOnly value={value}
             aria-label={`${label} link${suffix}`} onFocus={(e) => e.target.select()} />
      <button type="button" className="btn" onClick={copy} aria-label={`Copy ${label} link${suffix}`}>
        Copy
      </button>
      <span role="status">{copied ? 'Copied' : ''}</span>
    </div>
  );
}

export default LinkRow;
