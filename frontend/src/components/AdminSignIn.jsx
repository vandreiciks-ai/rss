import { useState } from 'react';
import rssService, { hasAdminToken, setAdminToken } from '../services/rssService';

/**
 * Footer control for the site admin. The token (RSS_ADMIN_TOKEN on the server) is kept in this tab
 * only and sent as X-Admin-Token. The server checks it on every change; this only toggles the UI.
 */
export default function AdminSignIn({ isAdmin, onChange }) {
  const [open, setOpen] = useState(false);
  const [token, setToken] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  const signIn = async (e) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    setAdminToken(token.trim());
    try {
      const status = await rssService.getAdminStatus();
      if (status.admin) {
        setOpen(false);
        setToken('');
        onChange(true);
      } else {
        setAdminToken(null);
        setError('Wrong token');
      }
    } catch (err) {
      setAdminToken(null);
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  const signOut = () => {
    setAdminToken(null);
    onChange(false);
  };

  if (isAdmin) {
    // Admin without a token = allowed by the server machine itself (local Tomcat); nothing to sign out of.
    return hasAdminToken()
      ? <button type="button" className="link" onClick={signOut}>Admin sign out</button>
      : null;
  }
  if (!open) {
    return <button type="button" className="link" onClick={() => setOpen(true)}>Admin</button>;
  }
  return (
    <form className="admin-signin" onSubmit={signIn}>
      <label>
        <span className="sr-only">Admin token</span>
        <input type="password" autoComplete="current-password" required value={token}
               onChange={(e) => setToken(e.target.value)} placeholder="Admin token" />
      </label>
      <button type="submit" className="btn" disabled={busy}>Sign in</button>
      <button type="button" className="link" onClick={() => { setOpen(false); setError(null); }}>Cancel</button>
      {error && <span className="error" role="alert">{error}</span>}
    </form>
  );
}
