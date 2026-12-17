import { useEffect, useState } from "react";
import { AuthError, myCases } from "./auth";
import type { Case } from "./cases";
import { formatDay } from "./format";
import Icon from "./Icon";
import { Link, Page } from "./Layout";
import { recipientLabel } from "./recipient";
import { useSession } from "./session";
import StatusBadge from "./status";

type Load = { step: "loading" } | { step: "done"; cases: Case[] } | { step: "failed"; message: string };

/** The logged-in citizen's cases, newest first (Mina-arenden-*.html), or the empty state. */
export default function MyCasesPage() {
  const session = useSession()!;
  const [load, setLoad] = useState<Load>({ step: "loading" });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let stopped = false;
    myCases().then(
      (cases) => !stopped && setLoad({ step: "done", cases }),
      (error: unknown) => {
        if (stopped) return;
        if (error instanceof AuthError && error.status === 401) {
          void session.refresh().then(() => session.navigate("/logga-in"));
          return;
        }
        setLoad({ step: "failed", message: error instanceof Error ? error.message : String(error) });
      },
    );
    return () => {
      stopped = true;
    };
  }, [attempt, session]);

  return (
    <Page>
      <div className="list-page" aria-busy={load.step === "loading"}>
        <div className="list-page__head">
          <h1 className="kf-h1">Mina ärenden</h1>
          {load.step === "done" && load.cases.length > 0 && (
            <Link to="/" className="kf-btn kf-btn--primary">
              <Icon name="plus" />
              Ny felanmälan
            </Link>
          )}
        </div>

        <div aria-live="polite">
          {session.notice && (
            <div
              className={`kf-alert kf-alert--${session.notice.kind === "success" ? "success" : "info"} notice`}
              role="status"
            >
              <Icon name={session.notice.kind === "success" ? "check" : "warning"} />
              <p>{session.notice.text}</p>
            </div>
          )}
        </div>

        {load.step === "loading" && (
          <p role="status" className="kf-small kf-muted loading">
            <span className="kf-spinner" aria-hidden="true" />
            Laddar dina ärenden…
          </p>
        )}
        {load.step === "loading" && (
          <div className="case-list" aria-hidden="true">
            {[0, 1, 2].map((row) => (
              <div key={row} className="kf-card kf-case skeleton-case">
                <span className="kf-skeleton skeleton-case__thumb" />
                <span className="skeleton-case__lines">
                  <span className="kf-skeleton skeleton-line skeleton-line--title" />
                  <span className="kf-skeleton skeleton-line" />
                </span>
              </div>
            ))}
          </div>
        )}

        {load.step === "failed" && (
          <div className="kf-alert kf-alert--error" role="alert">
            <Icon name="error" />
            <div className="alert-body">
              <p>{load.message}</p>
              <button
                type="button"
                className="kf-btn kf-btn--secondary kf-btn--sm"
                onClick={() => {
                  setLoad({ step: "loading" });
                  setAttempt((count) => count + 1);
                }}
              >
                Försök igen
              </button>
            </div>
          </div>
        )}

        {load.step === "done" && load.cases.length === 0 && (
          <section className="kf-card kf-empty empty">
            <span className="kf-empty__icon">
              <Icon name="inbox" size={32} />
            </span>
            <h2 className="kf-h2">Du har inga ärenden ännu</h2>
            <p className="kf-muted">
              När du har skickat en felanmälan visas den här, så att du kan följa vad som händer.
            </p>
            <Link to="/" className="kf-btn kf-btn--primary empty__action">
              Gör en felanmälan
            </Link>
          </section>
        )}

        {load.step === "done" && load.cases.length > 0 && (
          <ul className="case-list" aria-label="Dina ärenden">
            {load.cases.map((reported) => (
              <li key={reported.id} className="kf-card kf-case">
                <div className="kf-case__head">
                  <div className="kf-case__thumb">
                    {reported.imageKey && (
                      <img src={`/api/images/${reported.imageKey}`} alt="" loading="lazy" />
                    )}
                  </div>
                  <div className="kf-case__text">
                    <p className="kf-case__title">{reported.title}</p>
                    <p className="kf-case__meta">
                      {reported.recipient
                        ? recipientLabel(reported.recipient)
                        : (reported.municipality?.name ?? "Okänd kommun")}{" "}
                      · {formatDay(reported.createdAt)}
                    </p>
                  </div>
                </div>
                <StatusBadge reported={reported} />
              </li>
            ))}
          </ul>
        )}
      </div>
    </Page>
  );
}
