import { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';

const FOCUSABLE = 'button:not(:disabled), input:not(:disabled), [href], select:not(:disabled), textarea:not(:disabled)';

const HIDE_OPTIONS = [
  ['requireImage', 'Image'],
  ['requireDescription', 'Description'],
  ['requireDate', 'Date'],
  ['requireSecureLink', 'Secure link (https)'],
  ['hideDuplicateDescriptions', 'Duplicate descriptions'],
];

const KEYWORD_FIELDS = [
  ['TITLE', 'Title'],
  ['DESCRIPTION', 'Description'],
  ['LINK', 'Link'],
  ['IMAGE_URL', 'Image URL'],
];

const DEFAULT_RULES = {
  requireImage: false,
  requireDescription: false,
  requireDate: false,
  requireSecureLink: false,
  hideDuplicateDescriptions: false,
  includeKeywords: [],
  includeKeywordFields: ['TITLE', 'DESCRIPTION'],
  excludeKeywords: [],
  excludeKeywordFields: ['TITLE', 'DESCRIPTION'],
  autoCleanSourceName: false,
  cleanupPatterns: [],
};

function ChipInput({ label, values, onChange, placeholder }) {
  const [text, setText] = useState('');
  const add = () => {
    const v = text.trim();
    if (v && !values.includes(v)) onChange([...values, v]);
    setText('');
  };
  return (
    <div className="chip-input">
      <input type="text" aria-label={label} value={text} placeholder={placeholder}
             onChange={(e) => setText(e.target.value)}
             onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); add(); } }} />
      {values.length > 0 && (
        <ul className="chips" aria-label={`${label} list`}>
          {values.map((v) => (
            <li key={v} className="chip">
              <span>{v}</span>
              <button type="button" aria-label={`Remove ${v}`}
                      onClick={() => onChange(values.filter((x) => x !== v))}>×</button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function ApplyTo({ name, selected, onChange }) {
  const toggle = (key) => onChange(
    selected.includes(key) ? selected.filter((k) => k !== key) : [...selected, key]);
  return (
    <fieldset className="rules-group">
      <legend>Apply to</legend>
      <div className="check-row">
        {KEYWORD_FIELDS.map(([key, text]) => (
          <label key={key} className="check">
            <input type="checkbox" name={`${name}-${key}`} checked={selected.includes(key)}
                   onChange={() => toggle(key)} />
            {text}
          </label>
        ))}
      </div>
    </fieldset>
  );
}

/**
 * Editor for a feed's Feed_Rules. The caller supplies load() (promise of rules) and save(rules)
 * (promise). Options listed in hideOptions are not shown and are always sent as false.
 */
export default function FeedRulesForm({ title, load, save, hideOptions = [], onClose }) {
  const [rules, setRules] = useState(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState(null);

  useEffect(() => {
    let alive = true;
    load()
      .then((r) => {
        if (!alive) return;
        const merged = { ...DEFAULT_RULES, ...r };
        for (const k of ['includeKeywordFields', 'excludeKeywordFields']) {
          if (!merged[k] || merged[k].length === 0) merged[k] = DEFAULT_RULES[k];
        }
        for (const k of ['includeKeywords', 'excludeKeywords', 'cleanupPatterns']) {
          merged[k] = merged[k] || [];
        }
        setRules(merged);
      })
      .catch((e) => alive && setError(e.message));
    return () => { alive = false; };
    // The parent remounts this form (key) when the target feed changes.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const set = (patch) => setRules((r) => ({ ...r, ...patch }));

  const submit = async (e) => {
    e.preventDefault();
    setSaving(true);
    setError(null);
    try {
      const payload = { ...rules };
      for (const k of hideOptions) payload[k] = false;
      await save(payload);
      onClose();
    } catch (err) {
      setError(err.message);
    } finally {
      setSaving(false);
    }
  };

  const drawerRef = useRef(null);
  const headingRef = useRef(null);
  const savingRef = useRef(false);
  const onCloseRef = useRef(onClose);
  savingRef.current = saving;
  onCloseRef.current = onClose;

  const requestClose = () => { if (!savingRef.current) onCloseRef.current(); };

  // Focus management, scroll lock, Esc and Tab trapping.
  useEffect(() => {
    const opener = document.activeElement;
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    const panel = drawerRef.current;
    (panel.querySelector(FOCUSABLE) || headingRef.current)?.focus();

    const onKeyDown = (e) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        requestClose();
      } else if (e.key === 'Tab') {
        const items = [...panel.querySelectorAll(FOCUSABLE)];
        if (items.length === 0) { e.preventDefault(); headingRef.current?.focus(); return; }
        const first = items[0];
        const last = items[items.length - 1];
        if (!panel.contains(document.activeElement) || document.activeElement === headingRef.current) {
          e.preventDefault();
          (e.shiftKey ? last : first).focus();
        } else if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    };
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('keydown', onKeyDown);
      document.body.style.overflow = prevOverflow;
      if (opener && opener.isConnected && typeof opener.focus === 'function') opener.focus();
    };
  }, []);

  return createPortal(
    <>
      <div className="drawer-backdrop" onClick={requestClose} />
      <div className="drawer" role="dialog" aria-modal="true" aria-labelledby="rules-drawer-title" ref={drawerRef}>
        <header className="drawer-header">
          <div>
            <h2 id="rules-drawer-title" className="manager-title" tabIndex={-1} ref={headingRef}>Rules</h2>
            <p className="manager-note drawer-subtitle">{title}</p>
          </div>
          <button type="button" className="btn btn-icon" aria-label="Close rules"
                  disabled={saving} onClick={requestClose}>×</button>
        </header>
        <form className="drawer-form" onSubmit={submit} aria-labelledby="rules-drawer-title">
          <div className="drawer-body">
            {!rules && !error && <p className="manager-note">Loading…</p>}
      {rules && (
        <>
          <fieldset className="rules-group">
            <legend>Hide posts with</legend>
            <p className="manager-note">Posts are hidden when they lack the selected item.</p>
            <div className="check-grid">
              {HIDE_OPTIONS.filter(([key]) => !hideOptions.includes(key)).map(([key, text]) => (
                <label key={key} className="check">
                  <input type="checkbox" checked={!!rules[key]} onChange={(e) => set({ [key]: e.target.checked })} />
                  {key === 'hideDuplicateDescriptions' ? `Hide ${text.toLowerCase()}` : `Require ${text.toLowerCase()}`}
                </label>
              ))}
            </div>
          </fieldset>

          <fieldset className="rules-group">
            <legend>Whitelist</legend>
            <p className="manager-note">Only keep posts containing at least one of these words.</p>
            <ChipInput label="Whitelist keywords" values={rules.includeKeywords}
                       placeholder="Type a word and press Enter"
                       onChange={(v) => set({ includeKeywords: v })} />
            <ApplyTo name="include" selected={rules.includeKeywordFields}
                     onChange={(v) => set({ includeKeywordFields: v })} />
          </fieldset>

          <fieldset className="rules-group">
            <legend>Blacklist</legend>
            <p className="manager-note">Hide posts containing any of these words.</p>
            <ChipInput label="Blacklist keywords" values={rules.excludeKeywords}
                       placeholder="Type a word and press Enter"
                       onChange={(v) => set({ excludeKeywords: v })} />
            <ApplyTo name="exclude" selected={rules.excludeKeywordFields}
                     onChange={(v) => set({ excludeKeywordFields: v })} />
          </fieldset>

          <fieldset className="rules-group">
            <legend>Clean title</legend>
            <label className="check">
              <input type="checkbox" checked={!!rules.autoCleanSourceName}
                     onChange={(e) => set({ autoCleanSourceName: e.target.checked })} />
              Automatically remove the source name from titles
            </label>
            <p className="manager-note">Text to remove from titles</p>
            <ChipInput label="Cleanup patterns" values={rules.cleanupPatterns}
                       placeholder="Type text and press Enter"
                       onChange={(v) => set({ cleanupPatterns: v })} />
          </fieldset>
        </>
      )}
          </div>
          <footer className="drawer-footer">
            {error && <p className="error drawer-error" role="alert">{error}</p>}
            <div className="drawer-actions">
              <button type="button" className="btn" disabled={saving} onClick={requestClose}>Cancel</button>
              <button type="submit" className="btn btn-primary" disabled={saving || !rules}>Save rules</button>
            </div>
          </footer>
        </form>
      </div>
    </>,
    document.body,
  );
}
