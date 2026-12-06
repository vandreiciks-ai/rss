import { useEffect, useState } from 'react';
import LandingPage from './pages/LandingPage';
import FaqPage from './pages/FaqPage';
import ReaderApp from './components/ReaderApp';
import { currentRoute, interceptLinks, myHomePath, onLocationChange } from './router';
import './App.css';

/** Routes that no longer exist (/reader, /topic/..., /source/..., unknown paths) are replaced by /my. */
function resolveRoute() {
  const route = currentRoute();
  if (route.kind === 'legacy') {
    window.history.replaceState(null, '', myHomePath());
    return currentRoute();
  }
  return route;
}

/** Landing page at the bare home URL, the FAQ at /faq, the My feeds pages everywhere else. One link interceptor for all. */
export default function App() {
  const [kind, setKind] = useState(() => resolveRoute().kind);

  useEffect(() => {
    const stopLinks = interceptLinks();
    const stopListening = onLocationChange(() => setKind(resolveRoute().kind));
    return () => { stopLinks(); stopListening(); };
  }, []);

  if (kind === 'landing') return <LandingPage />;
  if (kind === 'faq') return <FaqPage />;
  return <ReaderApp />;
}
