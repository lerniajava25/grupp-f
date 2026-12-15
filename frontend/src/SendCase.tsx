import { useRef, useState } from "react";
import { CaseError, createCase, submitCase } from "./cases";
import type { Case, CaseDraft } from "./cases";

type Failure = { message: string; fields: string[] };

const sameDraft = (a: CaseDraft, b: CaseDraft) => JSON.stringify(a) === JSON.stringify(b);

const failureOf = (error: unknown): Failure =>
  error instanceof CaseError
    ? { message: error.message, fields: error.fields }
    : { message: "Något gick fel. Försök igen.", fields: [] };

/**
 * The "Skicka" button: creates the case (docs/api-cases.md) and approves it. Pressing again after
 * an error approves the same case, unless the fields changed since it was created.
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
  const inFlight = useRef(false); // state updates too late to stop a fast second press
  const created = useRef<{ draft: CaseDraft; id: string } | null>(null);

  async function send(current: CaseDraft) {
    if (inFlight.current) return;
    inFlight.current = true;
    setSending(true);
    setFailure(null);
    try {
      if (!created.current || !sameDraft(created.current.draft, current)) {
        created.current = null;
        const stored = await createCase(current);
        created.current = { draft: current, id: stored.id };
      }
      onSent(await submitCase(created.current.id));
    } catch (error) {
      setFailure(failureOf(error));
    } finally {
      inFlight.current = false;
      setSending(false);
    }
  }

  return (
    <div className="send-case">
      <div aria-live="polite">
        {failure && (
          <div className="error" role="alert">
            <p>{failure.message}</p>
            {failure.fields.length > 0 && (
              <ul>
                {failure.fields.map((field) => (
                  <li key={field}>{field}</li>
                ))}
              </ul>
            )}
          </div>
        )}
      </div>
      <button
        type="button"
        className="button primary send"
        disabled={!draft || sending}
        onClick={() => draft && void send(draft)}
      >
        {sending ? "Skickar…" : "Skicka"}
      </button>
      {!draft && <p className="hint">Välj en bild och en plats för att kunna skicka.</p>}
    </div>
  );
}
