import { useRef, useState } from "react";
import { CaseError, confirmCode, createCase, requestCode } from "./cases";
import type { Case, CaseDraft } from "./cases";
import Icon from "./Icon";

type Failure = { message: string; fields: string[] };

const sameDraft = (a: CaseDraft, b: CaseDraft) => JSON.stringify(a) === JSON.stringify(b);

const failureOf = (error: unknown): Failure =>
  error instanceof CaseError
    ? { message: error.message, fields: error.fields }
    : { message: "Något gick fel. Försök igen.", fields: [] };

const SIX_DIGITS = /^\d{6}$/;

/**
 * The "Skicka" button: creates the case (docs/api-cases.md) and mails a code to the reporter.
 * Then the code step: the right code submits the case. Pressing again after an error uses the
 * same case, unless the fields changed since it was created; changed fields also leave the code
 * step, because the code belongs to the case that was created.
 */
export default function SendCase({
  draft,
  onSent,
}: {
  draft: CaseDraft | null;
  onSent: (sent: Case) => void;
}) {
  const [sending, setSending] = useState(false);
  const [failure, setFailure] = useState<Failure | null>(null);
  const [codeFor, setCodeFor] = useState<{ draft: CaseDraft; id: string } | null>(null);
  const [code, setCode] = useState("");
  const [newCodeSent, setNewCodeSent] = useState(false);
  const inFlight = useRef(false); // state updates too late to stop a fast second press
  const created = useRef<{ draft: CaseDraft; id: string } | null>(null);

  // The code step only while the fields are those of the case the code was sent for.
  const awaitingCode = codeFor && draft && sameDraft(codeFor.draft, draft) ? codeFor : null;

  async function run(work: () => Promise<void>) {
    if (inFlight.current) return;
    inFlight.current = true;
    setSending(true);
    setFailure(null);
    try {
      await work();
    } catch (error) {
      setFailure(failureOf(error));
      if (error instanceof CaseError && error.needsNewCode) setCode("");
    } finally {
      inFlight.current = false;
      setSending(false);
    }
  }

  const send = (current: CaseDraft) =>
    run(async () => {
      if (!created.current || !sameDraft(created.current.draft, current)) {
        created.current = null;
        const stored = await createCase(current);
        created.current = { draft: current, id: stored.id };
      }
      const { id } = created.current;
      await requestCode(id);
      setCode("");
      setNewCodeSent(false);
      setCodeFor({ draft: current, id });
    });

  const sendNewCode = (id: string) =>
    run(async () => {
      setNewCodeSent(false);
      await requestCode(id);
      setCode("");
      setNewCodeSent(true);
    });

  const confirm = (id: string) =>
    run(async () => {
      onSent(await confirmCode(id, code));
    });

  const error = (
    <div aria-live="polite">
      {failure && (
        <div className="kf-alert kf-alert--error error" role="alert">
          <Icon name="error" />
          <div className="alert-body">
            <p>{failure.message}</p>
            {failure.fields.length > 0 && (
              <ul>
                {failure.fields.map((field) => (
                  <li key={field}>{field}</li>
                ))}
              </ul>
            )}
          </div>
        </div>
      )}
    </div>
  );

  if (awaitingCode) {
    const { id, draft: sentFor } = awaitingCode;
    return (
      <section className="kf-card card send-case" role="group" aria-labelledby="code-heading">
        <div>
          <p className="kf-eyebrow">Sista steget</p>
          <h2 className="kf-h2" id="code-heading">
            Bekräfta din e-post
          </h2>
        </div>
        <p className="kf-muted">
          Vi har skickat en kod till <strong>{sentFor.reporter.email.trim()}</strong>. Skriv in
          den här för att skicka ärendet. Koden gäller i 10 minuter.
        </p>
        <div className="kf-field">
          <label className="kf-label" htmlFor="code">
            Kod från mejlet
          </label>
          <input
            id="code"
            className="kf-input kf-mono code-input"
            value={code}
            onChange={(event) => setCode(event.target.value.replace(/\D/g, "").slice(0, 6))}
            inputMode="numeric"
            autoComplete="one-time-code"
            maxLength={6}
            placeholder="123456"
          />
          {newCodeSent && !failure && <p className="kf-hint hint">En ny kod är skickad.</p>}
        </div>
        {error}
        <div className="actions">
          <button
            type="button"
            className="kf-btn kf-btn--primary kf-btn--lg kf-btn--block button primary send"
            disabled={sending || !SIX_DIGITS.test(code)}
            onClick={() => void confirm(id)}
          >
            {sending ? "Skickar…" : "Bekräfta och skicka"}
          </button>
          <button
            type="button"
            className="kf-btn kf-btn--secondary kf-btn--block button"
            disabled={sending}
            onClick={() => void sendNewCode(id)}
          >
            Skicka en ny kod
          </button>
          <button
            type="button"
            className="kf-btn kf-btn--ghost kf-btn--block button"
            disabled={sending}
            onClick={() => {
              setCodeFor(null);
              setFailure(null);
            }}
          >
            Ändra uppgifter
          </button>
        </div>
      </section>
    );
  }

  return (
    <div className="send-case">
      {error}
      <button
        type="button"
        className="kf-btn kf-btn--primary kf-btn--lg kf-btn--block button primary send"
        disabled={!draft || sending}
        onClick={() => draft && void send(draft)}
      >
        {sending && <span className="kf-spinner" aria-hidden="true" />}
        {sending ? "Skickar…" : "Skicka"}
      </button>
      {!draft && (
        <p className="kf-small kf-muted hint">Välj en bild och en plats för att kunna skicka.</p>
      )}
    </div>
  );
}
