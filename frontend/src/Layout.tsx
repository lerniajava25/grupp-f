import type { ReactNode } from "react";
import { BrandMark } from "./Icon";

/** The top bar (Toppmeny.html, logged out) without any menu: the demo has no login yet. */
export function TopBar() {
  return (
    <header className="kf-topbar header">
      <a className="kf-brand" href="/">
        <BrandMark />
        <span className="kf-brand__text">
          <span className="kf-brand__name">KommunFix</span>
          <span className="kf-brand__tag">Enklare felanmälan</span>
        </span>
      </a>
      <span className="kf-tag kf-tag--edited">Demo</span>
    </header>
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
export function Page({ children }: { children: ReactNode }) {
  return (
    <div className="kf app">
      <TopBar />
      <main className="kf-main">{children}</main>
      <Footer />
    </div>
  );
}
