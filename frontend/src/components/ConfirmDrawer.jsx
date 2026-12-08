import { useEffect, useId, useRef } from 'react';
import { createPortal } from 'react-dom';

const FOCUSABLE = 'button:not(:disabled), input:not(:disabled), [href], select:not(:disabled), textarea:not(:disabled)';

/**
 * Right-side confirmation drawer, styled and behaving like the Rules drawer.
 * Initial focus goes to Cancel, the safer default for a destructive action.
 */
export default function ConfirmDrawer({
  title, subtitle, children, confirmLabel, cancelLabel = 'Cancel',
  danger = false, busy = false, onConfirm, onCancel,
}) {
  const titleId = useId();
  const drawerRef = useRef(null);
  const headingRef = useRef(null);
  const cancelRef = useRef(null);
  const busyRef = useRef(busy);
  const onCancelRef = useRef(onCancel);
  busyRef.current = busy;
  onCancelRef.current = onCancel;

  const requestClose = () => { if (!busyRef.current) onCancelRef.current(); };

  // Focus management, scroll lock, Esc and Tab trapping.
  useEffect(() => {
    const opener = document.activeElement;
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    const panel = drawerRef.current;
    (cancelRef.current || headingRef.current)?.focus();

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
      <div className="drawer" role="dialog" aria-modal="true" aria-labelledby={titleId} ref={drawerRef}>
        <header className="drawer-header">
          <div>
            <h2 id={titleId} className="manager-title" tabIndex={-1} ref={headingRef}>{title}</h2>
            {subtitle && <p className="manager-note drawer-subtitle">{subtitle}</p>}
          </div>
          <button type="button" className="btn btn-icon" aria-label="Close"
                  disabled={busy} onClick={requestClose}>×</button>
        </header>
        <div className="drawer-body confirm-body">{children}</div>
        <footer className="drawer-footer">
          <div className="drawer-actions">
            <button type="button" className="btn" ref={cancelRef} disabled={busy}
                    onClick={requestClose}>{cancelLabel}</button>
            <button type="button" className={`btn ${danger ? 'btn-danger' : 'btn-primary'}`}
                    disabled={busy} onClick={onConfirm}>{confirmLabel}</button>
          </div>
        </footer>
      </div>
    </>,
    document.body,
  );
}
