import { useEffect, useState } from "react";
import { FINAL_STATUSES, getCase, statusText } from "./cases";
import type { Case } from "./cases";

const POLL_MS = 5000;

/** The receipt after submit. Reads the status every 5 s until nothing more happens by itself. */
export default function Receipt({ initial }: { initial: Case }) {
  const [current, setCurrent] = useState(initial);
  const [stale, setStale] = useState(false);

  useEffect(() => {
    if (FINAL_STATUSES.has(initial.status)) return;
    let stopped = false;
    let timer: ReturnType<typeof setTimeout>;
    const poll = async () => {
      try {
        const read = await getCase(initial.id);
        if (stopped) return;
        setCurrent(read);
        setStale(false);
        if (FINAL_STATUSES.has(read.status)) return;
      } catch {
        if (stopped) return;
        setStale(true); // the last known status still holds; the next read may work
      }
      timer = setTimeout(() => void poll(), POLL_MS);
    };
    timer = setTimeout(() => void poll(), POLL_MS);
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, [initial]);

  return (
    <section className="card receipt">
      <h1>Tack! Din felanmälan är mottagen</h1>
      <dl>
        <dt>Ärendenummer</dt>
        <dd className="case-id">{current.id}</dd>
        <dt>Kommun</dt>
        <dd>{current.municipality?.name ?? "Okänd"}</dd>
        <dt>Status</dt>
        <dd role="status">{statusText(current.status)}</dd>
      </dl>
      {stale && (
        <p className="hint">Kunde inte hämta den senaste statusen. Vi försöker igen strax.</p>
      )}
      <p className="hint">Du behöver inte göra något mer. Spara gärna ärendenumret.</p>
    </section>
  );
}
