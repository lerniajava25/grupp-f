import { useCallback, useEffect, useMemo, useState } from "react";
import { LoginPage, RegisterPage } from "./AccountPages";
import App from "./App";
import { loadCsrfToken, logout as endSession, me } from "./auth";
import type { Account } from "./auth";
import type { Notice } from "./claim";
import Icon from "./Icon";
import { Link, Page } from "./Layout";
import MyCasesPage from "./MyCasesPage";
import { homeOf, SessionContext } from "./session";
import type { Session } from "./session";
import StaffPage from "./StaffPage";

const TITLES: Record<string, string> = {
  "/": "Ny felanmälan",
  "/logga-in": "Logga in",
  "/skapa-konto": "Skapa konto",
  "/mina-arenden": "Mina ärenden",
  "/personal": "Personal",
};

const EMPTY_REPORTER = { firstName: "", lastName: "", email: "", phone: "", address: "" };

/**
 * The whole app: who is logged in (GET /api/me at start) and which page is shown, by the URL's
 * path. Nginx serves index.html for every path, so a reload keeps the page.
 */
export default function Root() {
  const [account, setAccount] = useState<Account | null | undefined>(undefined);
  const [path, setPath] = useState(() => window.location.pathname);
  // The report form starts over when someone logs in or out, not when the first answer of
  // /api/me arrives: a photo chosen while it loads must stay.
  const [formOf, setFormOf] = useState<Account | null | undefined>(undefined);
  const [form, setForm] = useState(0);
  const [notice, setNotice] = useState<Notice | null>(null);
  if (account !== formOf) {
    setFormOf(account);
    if (formOf !== undefined && formOf?.email !== account?.email) setForm(form + 1);
  }

  const refresh = useCallback(async () => {
    try {
      const current = await me();
      setAccount(current);
      return current;
    } catch {
      setAccount(null);
      return null;
    }
  }, []);

  useEffect(() => {
    const back = () => {
      setNotice(null);
      setPath(window.location.pathname);
    };
    window.addEventListener("popstate", back);
    void loadCsrfToken().then(refresh);
    return () => window.removeEventListener("popstate", back);
  }, [refresh]);

  // One title per page, so tabs, history and screen readers say where the user is.
  useEffect(() => {
    document.title = `${TITLES[path] ?? "Sidan finns inte"} – KommunFix`;
  }, [path]);

  const navigate = useCallback((to: string, shown?: Notice) => {
    const moved = to !== window.location.pathname;
    if (moved) window.history.pushState(null, "", to);
    // A notice belongs to the page it was given to: it goes away when the user moves on.
    if (shown) setNotice(shown);
    else if (moved) setNotice(null);
    setPath(to);
    window.scrollTo(0, 0);
  }, []);

  const logout = useCallback(async () => {
    try {
      await endSession();
    } finally {
      await loadCsrfToken();
      setAccount(null);
      navigate("/");
    }
  }, [navigate]);

  const session = useMemo<Session>(
    () => ({ account, path, navigate, notice, refresh, logout }),
    [account, path, navigate, notice, refresh, logout],
  );

  return <SessionContext.Provider value={session}>{pageFor(path, account, navigate, form)}</SessionContext.Provider>;
}

function pageFor(
  path: string,
  account: Account | null | undefined,
  navigate: (to: string) => void,
  form: number,
) {
  switch (path) {
    case "/":
      // A citizen's email is filled in; the code step still confirms it (accounts have no email
      // verification). The key resets the form when someone logs in or out.
      return (
        <App
          key={form}
          reporter={account?.role === "CITIZEN" ? { ...EMPTY_REPORTER, email: account.email } : undefined}
        />
      );
    case "/logga-in":
    case "/skapa-konto":
      if (account) return <Redirect to={homeOf(account)} navigate={navigate} />;
      return path === "/logga-in" ? <LoginPage /> : <RegisterPage />;
    case "/mina-arenden":
      return guarded(account, "CITIZEN", <MyCasesPage />, navigate);
    case "/personal":
      return guarded(account, "STAFF", <StaffPage />, navigate);
    default:
      return <NotFound />;
  }
}

function guarded(
  account: Account | null | undefined,
  role: Account["role"],
  page: React.ReactElement,
  navigate: (to: string) => void,
) {
  if (account === undefined) return <Loading />;
  if (account === null) return <Redirect to="/logga-in" navigate={navigate} />;
  if (account.role !== role) return <Redirect to={homeOf(account)} navigate={navigate} />;
  return page;
}

function Redirect({ to, navigate }: { to: string; navigate: (to: string) => void }) {
  useEffect(() => {
    window.history.replaceState(null, "", to);
    navigate(to);
  }, [to, navigate]);
  return <Loading />;
}

function Loading() {
  return (
    <Page>
      <p role="status" className="kf-small kf-muted loading list-page">
        <span className="kf-spinner" aria-hidden="true" />
        Laddar…
      </p>
    </Page>
  );
}

/** Status-404-*.html, for a path the app does not have. */
function NotFound() {
  return (
    <Page>
      <div className="not-found">
        <div className="kf-empty">
          <span className="kf-empty__icon kf-empty__icon--neutral">
            <Icon name="search" size={32} />
          </span>
          <h1 className="kf-h1 kf-h1--sm">Sidan finns inte.</h1>
          <p className="kf-muted">Kontrollera länken, eller börja om från startsidan.</p>
          <Link to="/" className="kf-btn kf-btn--primary kf-btn--block not-found__action">
            Till startsidan
          </Link>
        </div>
      </div>
    </Page>
  );
}
