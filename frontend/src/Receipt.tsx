import { useEffect, useState } from "react";
import { FINAL_STATUSES, getCase, statusText } from "./cases";
import type { Case, CaseStatus } from "./cases";
import Icon from "./Icon";
import type { IconName } from "./Icon";
import { PRIVATE_ROAD_NOTE, recipientLabel } from "./recipient";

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

  const recipient = current.recipient;
  const toTrafikverket = recipient?.roadOwner === "STATE";
  const look = LOOKS[current.status];

  return (
    <section className="kf-card card receipt">
      <div className="receipt__head">
        <span className="kf-place__icon receipt__icon">
          <Icon name="check" size={28} />
        </span>
        <h1 className="kf-h1">Tack! Din felanmälan är mottagen</h1>
      </div>
      <div role="status">
        <span className={`kf-status kf-status--${look.variant}`}>
          <Icon name={look.icon} size={18} />
          <span>{statusText(current.status, toTrafikverket)}</span>
        </span>
      </div>
      <div className="receipt__id">
        <p className="kf-small kf-muted">Ärendenummer</p>
        <p className="kf-mono case-id">{current.id}</p>
      </div>
      <dl className="kf-meta">
        <div className="kf-meta__row">
          <dt>Skickas till</dt>
          <dd>{recipient ? recipientLabel(recipient) : (current.municipality?.name ?? "Okänd")}</dd>
        </div>
      </dl>
      {recipient?.roadOwner === "PRIVATE" && (
        <p className="kf-small kf-muted hint">{PRIVATE_ROAD_NOTE}</p>
      )}
      {stale && (
        <p className="kf-small kf-muted hint">
          Kunde inte hämta den senaste statusen. Vi försöker igen strax.
        </p>
      )}
      <p className="kf-small kf-muted hint">
        Du behöver inte göra något mer. Spara gärna ärendenumret.
      </p>
    </section>
  );
}

/** The status badge of each status (Komponenter-arenden.html). */
const LOOKS: Record<CaseStatus, { variant: string; icon: IconName }> = {
  DRAFT: { variant: "received", icon: "inbox" },
  SUBMITTED: { variant: "received", icon: "inbox" },
  DELIVERY_FAILED: { variant: "delayed", icon: "clock" },
  SENT: { variant: "sent", icon: "send" },
  NEEDS_ATTENTION: { variant: "manual", icon: "person" },
};
