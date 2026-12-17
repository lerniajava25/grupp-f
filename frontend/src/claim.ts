// A guest's case moves into an account (docs/api-cases.md, POST /api/cases/{id}/claim). The
// receipt remembers which case to claim while the user creates an account or logs in: only the
// case id, in sessionStorage (this tab). The case key never leaves its HttpOnly cookie.
import { claimCase, me } from "./auth";

const PENDING = "kf.claim";
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export type Notice = { kind: "success" | "warning"; text: string };

export const CLAIMED: Notice = { kind: "success", text: "Ärendet har lagts till på ditt konto." };
export const CLAIM_FAILED: Notice = {
  kind: "warning",
  text: "Du är inloggad, men ärendet kunde inte läggas till på ditt konto. Det går fortfarande att öppna i den här webbläsaren.",
};

/** The receipt's "Skapa konto" and "Logga in": claim this case after the login. */
export function rememberClaim(caseId: string): void {
  try {
    if (UUID.test(caseId)) window.sessionStorage.setItem(PENDING, caseId);
  } catch {
    // No storage (private mode): the login still works, the case stays in this browser.
  }
}

function takePending(): string | null {
  try {
    const caseId = window.sessionStorage.getItem(PENDING);
    window.sessionStorage.removeItem(PENDING);
    return caseId && UUID.test(caseId) ? caseId : null;
  } catch {
    return null;
  }
}

/**
 * Right after a login or registration: claims the remembered case, once. Null if there was none,
 * or the account is not a citizen's (staff do not own cases). Never throws: the login has already
 * worked, a failed claim is only a message.
 */
export async function claimPending(): Promise<Notice | null> {
  const caseId = takePending();
  if (!caseId) return null;
  try {
    const account = await me();
    if (account?.role !== "CITIZEN") return null;
    await claimCase(caseId);
    return CLAIMED;
  } catch {
    return CLAIM_FAILED;
  }
}
