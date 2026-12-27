import { useEffect, useRef } from 'react';
import { Link, Outlet, useLocation } from 'react-router';
import { DatasetBar } from './components/DatasetBar';
import { TimetableProvider } from './components/Timetable';

export function App() {
  const { pathname } = useLocation();
  const main = useRef<HTMLElement>(null);
  const first = useRef(true);

  // A new page starts at its top, and screen readers continue from there.
  useEffect(() => {
    if (first.current) {
      first.current = false;
      return;
    }
    window.scrollTo(0, 0);
    main.current?.focus({ preventScroll: true });
  }, [pathname]);

  return (
    <TimetableProvider>
      <a className="skip-link" href="#content">
        Skip to content
      </a>
      <header className="site-header">
        <Link to="/" className="brand">
          <img src="/mark.svg" alt="" width="32" height="32" />
          <span>Last Train Home</span>
        </Link>
      </header>
      <DatasetBar />
      <main id="content" ref={main} tabIndex={-1}>
        <Outlet />
      </main>
    </TimetableProvider>
  );
}
