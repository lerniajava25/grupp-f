import { useId, useState } from "react";
import type { MouseEvent, ReactNode } from "react";
import Icon, { BrandMark } from "./Icon";
import { useSession } from "./session";

/** A link inside the app: changes the page without reloading it. */
export function Link({
  to,
  className,
  current,
  children,
  onFollow,
}: {
  to: string;
  className?: string;
  current?: boolean;
  children: ReactNode;
  onFollow?: () => void;
}) {
  const session = useSession();
  const follow = (event: MouseEvent<HTMLAnchorElement>) => {
    if (!session || event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) return;
    event.preventDefault();
    onFollow?.();
    session.navigate(to);
  };
  return (
    <a href={to} className={className} aria-current={current ? "page" : undefined} onClick={follow}>
      {children}
    </a>
  );
}

type NavItem = { label: string; to?: string; action?: () => void };

/**
 * The top bar (Toppmeny.html) in its three versions: logged out ("Logga in"), citizen ("Mina
 * ärenden", "Logga ut") and staff (dark, "Personal"). On a phone a logged-in user's links are in a
 * menu. Without a session (the report form on its own) only the brand and the demo tag.
 */
export function TopBar() {
  const session = useSession();
  const [open, setOpen] = useState(false);
  const menuId = useId();
  const account = session?.account;
  const staff = account?.role === "STAFF";

  const items: NavItem[] = !session
    ? []
    : account === undefined
      ? []
      : account === null
        ? [{ label: "Logga in", to: "/logga-in" }]
        : [
            staff
              ? { label: "Personal", to: "/personal" }
              : { label: "Mina ärenden", to: "/mina-arenden" },
            { label: "Logga ut", action: () => void session.logout() },
          ];

  const item = (entry: NavItem) =>
    entry.to ? (
      <Link
        key={entry.label}
        to={entry.to}
        className="kf-nav__link"
        current={session?.path === entry.to}
        onFollow={() => setOpen(false)}
      >
        {entry.label}
      </Link>
    ) : (
      <button
        key={entry.label}
        type="button"
        className="kf-nav__link"
        onClick={() => {
          setOpen(false);
          entry.action?.();
        }}
      >
        {entry.label}
      </button>
    );

  const brand = (
    <Link to={staff ? "/personal" : "/"} className="kf-brand">
      <BrandMark />
      <span className="kf-brand__text">
        <span className="kf-brand__name">KommunFix</span>
        <span className="kf-brand__tag">Enklare felanmälan</span>
      </span>
    </Link>
  );
  const loggedIn = Boolean(account);

  return (
    <>
      <header className={`kf-topbar header${staff ? " kf-topbar--staff" : ""}`}>
        {staff ? (
          <div className="header__brand">
            {brand}
            <span className="kf-stafftag">Personal</span>
          </div>
        ) : (
          brand
        )}
        {!staff && <span className="kf-tag kf-tag--edited demo-tag">Demo</span>}
        {items.length > 0 && (
          <nav className={`kf-nav${loggedIn ? " nav--wide" : ""}`} aria-label="Meny">
            {items.map(item)}
          </nav>
        )}
        {loggedIn && (
          <div className="kf-nav nav--narrow">
            <button
              type="button"
              className="kf-nav__link"
              aria-expanded={open}
              aria-controls={menuId}
              onClick={() => setOpen((current) => !current)}
            >
              <Icon name={open ? "close" : "menu"} />
              {open ? "Stäng" : "Meny"}
            </button>
          </div>
        )}
      </header>
      {loggedIn && open && (
        <nav id={menuId} className={`kf-menu nav--narrow${staff ? " kf-menu--staff" : ""}`} aria-label="Meny">
          {items.map(item)}
        </nav>
      )}
    </>
  );
}

export function Footer() {
  return (
    <footer className="kf-footer">
      <p>KommunFix – En enklare väg till en bättre offentlig miljö</p>
      <p>Ett skolprojekt, inte en myndighetstjänst.</p>
    </footer>
  );
}

/** A whole page: the top bar, the content and the footer. */
export function Page({ children, sunken = false }: { children: ReactNode; sunken?: boolean }) {
  return (
    <div className="kf app">
      <TopBar />
      <main className={`kf-main${sunken ? " main--sunken" : ""}`}>{children}</main>
      <Footer />
    </div>
  );
}
