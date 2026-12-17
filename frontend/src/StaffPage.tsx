import { useCallback, useEffect, useRef, useState } from "react";
import { AuthError, needsAttention, resend } from "./auth";
import type { NeedsAttentionCase } from "./auth";
import { formatMoment } from "./format";
import Icon from "./Icon";
import { Page } from "./Layout";
import { useSession } from "./session";

type Load =
  | { step: "loading" }
  | { step: "done"; cases: NeedsAttentionCase[] }
  | { step: "failed"; message: string };

const NO_MUNICIPALITY = "Ärendet saknar kommun och kan inte skickas.";
const ALREADY_HANDLED = "Ärendet behöver inte längre åtgärd. Någon har redan skickat det.";

const reasonText = (found: NeedsAttentionCase) =>
  found.reason === "NO_MUNICIPALITY"
    ? "Ärendet saknar kommun."
    : `Leveransen misslyckades efter ${found.attemptsStarted} försök.`;

// "Senaste fel": the backend's reason codes (FailureReason, docs/api-cases.md) in Swedish.
const FAILURE_TEXTS: Record<string, string> = {
  RECIPIENT_REJECTED: "Mottagaren avvisade adressen.",
  DELIVERY_REJECTED: "Mottagarens e-postserver avvisade meddelandet.",
  IMAGE_MISSING: "Bilden saknas i lagringen.",
  ATTEMPTS_EXHAUSTED: "Alla automatiska försök misslyckades.",
  NO_MUNICIPALITY: "Ingen kommun hittades för platsen.",
  TEMPORARY_ERROR: "Tillfälligt fel hos mottagaren.",
};

/** The last failure in words; null for a case without a code. The code itself is never shown. */
const failureText = (found: NeedsAttentionCase) =>
  found.lastFailure ? (FAILURE_TEXTS[found.lastFailure] ?? "Okänt fel.") : null;

/** The 409 of "Skicka igen" in words; anything else as the backend's Swedish title. */
function resendError(error: unknown): string {
  if (error instanceof AuthError) {
    if (error.status === 409 && error.body.reason === "NO_MUNICIPALITY") return NO_MUNICIPALITY;
    if (error.status === 409 && typeof error.body.currentStatus === "string") return ALREADY_HANDLED;
    return error.message;
  }
  return "Något gick fel. Försök igen.";
}

/**
 * Staff: every case that needs attention (Personal-*.html), with "Skicka igen" behind a
 * confirmation (Personal-bekrafta-*.html). A table on a desktop, cards on a phone (the same table,
 * laid out by CSS).
 */
export default function StaffPage() {
  const session = useSession()!;
  const [load, setLoad] = useState<Load>({ step: "loading" });
  const [confirming, setConfirming] = useState<NeedsAttentionCase | null>(null);
  const [sending, setSending] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [sent, setSent] = useState<string | null>(null);

  const reload = useCallback(() => {
    setLoad({ step: "loading" });
    needsAttention().then(
      (cases) => setLoad({ step: "done", cases }),
      (error: unknown) => {
        if (error instanceof AuthError && (error.status === 401 || error.status === 403)) {
          void session.refresh().then(() => session.navigate("/logga-in"));
          return;
        }
        setLoad({ step: "failed", message: error instanceof Error ? error.message : String(error) });
      },
    );
  }, [session]);

  useEffect(() => {
    // The first load; later ones come from "Uppdatera listan".
    reload();
  }, [reload]);

  async function sendAgain(found: NeedsAttentionCase) {
    setConfirming(null);
    setSending(found.id);
    setSent(null);
    setErrors((current) => {
      const rest = { ...current };
      delete rest[found.id];
      return rest;
    });
    try {
      await resend(found.id);
      setLoad((current) =>
        current.step === "done"
          ? { step: "done", cases: current.cases.filter((one) => one.id !== found.id) }
          : current,
      );
      setSent(found.title);
    } catch (error) {
      if (error instanceof AuthError && error.status === 401) {
        void session.refresh().then(() => session.navigate("/logga-in"));
        return;
      }
      setErrors((current) => ({ ...current, [found.id]: resendError(error) }));
    } finally {
      setSending(null);
    }
  }

  return (
    <Page sunken>
      <div className="list-page list-page--wide" aria-busy={load.step === "loading"}>
        <div className="list-page__head">
          <div className="intro-text">
            <h1 className="kf-h1">Ärenden som behöver åtgärd</h1>
            <p className="kf-muted">
              Leveransen till kommunen har misslyckats. Kontrollera ärendet och skicka igen.
            </p>
          </div>
          <button
            type="button"
            className="kf-btn kf-btn--secondary kf-btn--sm"
            onClick={reload}
            disabled={load.step === "loading"}
          >
            <Icon name="retry" />
            Uppdatera listan
          </button>
        </div>

        <div aria-live="polite">
          {sent && (
            <div className="kf-alert kf-alert--success notice" role="status">
              <Icon name="check" />
              <p>
                <span className="kf-alert__title">Skickas igen</span>
                ”{sent}” skickas på nytt. Det försvinner från listan.
              </p>
            </div>
          )}
        </div>

        {load.step === "loading" && (
          <p role="status" className="kf-small kf-muted loading">
            <span className="kf-spinner" aria-hidden="true" />
            Laddar ärenden…
          </p>
        )}
        {load.step === "loading" && (
          <div className="kf-card skeleton-table" aria-hidden="true">
            {[0, 1, 2].map((row) => (
              <div key={row} className="skeleton-table__row">
                <span className="kf-skeleton skeleton-line skeleton-line--title" />
                <span className="kf-skeleton skeleton-line" />
              </div>
            ))}
          </div>
        )}

        {load.step === "failed" && (
          <div className="kf-alert kf-alert--error" role="alert">
            <Icon name="error" />
            <p>{load.message}</p>
          </div>
        )}

        {load.step === "done" && load.cases.length === 0 && (
          <section className="kf-card kf-empty empty">
            <span className="kf-empty__icon">
              <Icon name="check" size={32} />
            </span>
            <h2 className="kf-h2">Inga ärenden behöver åtgärd</h2>
            <p className="kf-muted">Alla ärenden har levererats eller väntar på ett automatiskt försök.</p>
          </section>
        )}

        {load.step === "done" && load.cases.length > 0 && (
          <div className="table-scroll">
            <table className="kf-table staff-table">
              <thead>
                <tr>
                  <th scope="col">Ärende</th>
                  <th scope="col">Kommun</th>
                  <th scope="col">Mottaget</th>
                  <th scope="col">Orsak</th>
                  <th scope="col">Åtgärd</th>
                </tr>
              </thead>
              <tbody>
                {load.cases.map((found) => (
                  <tr key={found.id}>
                    <th scope="row">
                      <span className="kf-case__title">{found.title}</span>
                      <span className="kf-case__meta">{found.category}</span>
                      <span className="kf-mono kf-xs kf-muted case-number">{found.id}</span>
                    </th>
                    <td data-label="Kommun">
                      {found.municipality ? (
                        found.municipality.name
                      ) : (
                        <span className="kf-flag">
                          <Icon name="warning" size={18} />
                          Saknas
                        </span>
                      )}
                    </td>
                    <td data-label="Mottaget">{formatMoment(found.createdAt)}</td>
                    <td data-label="Orsak">
                      <span className="kf-status kf-status--manual">
                        <Icon name="person" size={18} />
                        <span>{reasonText(found)}</span>
                      </span>
                      {failureText(found) && (
                        <p className="kf-small staff-table__failure">
                          <span className="kf-xs kf-muted staff-table__failure-label">Senaste fel</span>
                          {failureText(found)}
                        </p>
                      )}
                    </td>
                    <td className="staff-table__cell-action">
                      <div className="staff-table__action">
                      <button
                        type="button"
                        className={`kf-btn kf-btn--secondary kf-btn--sm${
                          sending === found.id ? " is-loading" : ""
                        }`}
                        aria-label={`Skicka igen: ${found.title}`}
                        aria-busy={sending === found.id || undefined}
                        disabled={sending !== null}
                        onClick={() => setConfirming(found)}
                      >
                        {sending === found.id && <span className="kf-spinner" aria-hidden="true" />}
                        {sending === found.id ? "Skickar…" : "Skicka igen"}
                      </button>
                      {errors[found.id] && (
                        <p className="kf-error-text" role="alert">
                          <Icon name="error" size={18} />
                          <span>{errors[found.id]}</span>
                        </p>
                      )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
      {confirming && (
        <ConfirmResend
          found={confirming}
          onCancel={() => setConfirming(null)}
          onConfirm={() => void sendAgain(confirming)}
        />
      )}
    </Page>
  );
}

/** The confirmation dialog: focus starts on "Skicka igen", Escape and "Avbryt" close it. */
function ConfirmResend({
  found,
  onCancel,
  onConfirm,
}: {
  found: NeedsAttentionCase;
  onCancel: () => void;
  onConfirm: () => void;
}) {
  const confirm = useRef<HTMLButtonElement>(null);
  const cancel = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    const before = document.activeElement as HTMLElement | null;
    confirm.current?.focus();
    return () => before?.focus();
  }, []);

  return (
    <div
      className="kf-scrim scrim"
      onKeyDown={(event) => {
        if (event.key === "Escape") onCancel();
        if (event.key === "Tab") {
          // Keep the focus on the dialog's two buttons.
          const next =
            document.activeElement === confirm.current ? cancel.current : confirm.current;
          event.preventDefault();
          next?.focus();
        }
      }}
    >
      <div
        className="kf-dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby="resend-title"
        aria-describedby="resend-text"
      >
        <h2 className="kf-h2" id="resend-title">
          Skicka ärendet igen?
        </h2>
        <p className="kf-muted dialog__text" id="resend-text">
          ”{found.title}” skickas på nytt till {found.municipality?.name ?? "kommunen"}, med alla
          automatiska försök igen.
        </p>
        <div className="dialog__actions">
          <button ref={cancel} type="button" className="kf-btn kf-btn--secondary" onClick={onCancel}>
            Avbryt
          </button>
          <button ref={confirm} type="button" className="kf-btn kf-btn--primary" onClick={onConfirm}>
            Skicka igen
          </button>
        </div>
      </div>
    </div>
  );
}
