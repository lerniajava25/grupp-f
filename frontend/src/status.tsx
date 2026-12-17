import { statusText } from "./cases";
import type { Case, CaseStatus } from "./cases";
import Icon from "./Icon";
import type { IconName } from "./Icon";

/** The status badge of each status (Komponenter-arenden.html). */
const LOOKS: Record<CaseStatus, { variant: string; icon: IconName }> = {
  DRAFT: { variant: "received", icon: "inbox" },
  SUBMITTED: { variant: "received", icon: "inbox" },
  DELIVERY_FAILED: { variant: "delayed", icon: "clock" },
  SENT: { variant: "sent", icon: "send" },
  NEEDS_ATTENTION: { variant: "manual", icon: "person" },
};

/** The status of a case for its reporter, as the design's badge. */
export default function StatusBadge({ reported }: { reported: Pick<Case, "status" | "recipient"> }) {
  const look = LOOKS[reported.status];
  const toTrafikverket = reported.recipient?.roadOwner === "STATE";
  return (
    <span className={`kf-status kf-status--${look.variant}`}>
      <Icon name={look.icon} size={18} />
      <span>{statusText(reported.status, toTrafikverket)}</span>
    </span>
  );
}
