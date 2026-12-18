// Accounts and the lists that need a login: docs/api-accounts.md and docs/api-cases.md. The
// session is the HttpOnly cookie KF_SESSION, sent by the browser; nothing about the login is kept
// in the page or in browser storage.
import { OFFLINE, SERVER, TOO_MANY } from "./api";
import type { Case } from "./cases";
import { withCsrf } from "./csrf";

export type Role = "CITIZEN" | "STAFF";
export type Account = { email: string; role: Role };

export type NeedsAttentionCase = {
  id: string;
  title: string;
  category: string;
  municipality: { code: string; name: string } | null;
  createdAt: string;
  attemptsStarted: number;
  lastEventAt: string;
  reason: "DELIVERY_GAVE_UP" | "NO_MUNICIPALITY";
  /** A code for why the last delivery failed; missing or null for a case from before the codes. */
  lastFailure?: string | null;
};

export const LOGIN_FAILED =
  "Fel e-post eller lösenord. Efter 5 misslyckade försök låses kontot i 15 minuter.";
export const EMAIL_TAKEN = "E-postadressen används redan. Logga in i stället.";
export const NOT_LOGGED_IN = "Du är inte inloggad längre. Logga in igen.";
const STALE_TOKEN = "Sidan var inaktuell. Försök igen.";

/** An error with a Swedish message; `fields` names invalid fields, `status` is the HTTP status. */
export class AuthError extends Error {
  readonly status: number;
  readonly fields: string[];
  readonly body: Record<string, unknown>;

  constructor(message: string, status: number, fields: string[] = [], body = {}) {
    super(message);
    this.status = status;
    this.fields = fields;
    this.body = body;
  }
}

async function call(url: string, init: RequestInit = {}) {
  let response: Response;
  let text: string;
  try {
    response = await fetch(url, withCsrf(init));
    text = await response.text();
  } catch {
    throw new AuthError(OFFLINE, 0);
  }
  let body: Record<string, unknown> = {};
  try {
    body = text ? JSON.parse(text) : {};
  } catch {
    // Not JSON (e.g. Nginx's error pages): the status decides.
  }
  return { status: response.status, ok: response.ok, body };
}

const json = (body: unknown): RequestInit => ({
  method: "POST",
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify(body),
});

function errorOf(status: number, body: Record<string, unknown>): AuthError {
  const fields = Array.isArray(body.fields)
    ? body.fields.filter((field): field is string => typeof field === "string")
    : [];
  if (status === 401) return new AuthError(NOT_LOGGED_IN, status, [], body);
  if (status === 403 && body.title === "Säkerhetstoken saknas") {
    return new AuthError(STALE_TOKEN, status, [], body);
  }
  if (status === 429) return new AuthError(TOO_MANY, status, [], body);
  if (status >= 500 || typeof body.title !== "string") return new AuthError(SERVER, status);
  return new AuthError(body.title, status, fields, body);
}

/** Sets the XSRF-TOKEN cookie. Called at start and after logout. */
export async function loadCsrfToken(): Promise<void> {
  try {
    await fetch("/api/auth/csrf");
  } catch {
    // Offline: the next request says so.
  }
}

/** Who is logged in, or null. */
export async function me(): Promise<Account | null> {
  const { status, ok, body } = await call("/api/me");
  if (status === 401) return null;
  if (!ok) throw errorOf(status, body);
  return body as Account;
}

export async function login(email: string, password: string): Promise<void> {
  const { status, ok, body } = await call("/api/auth/login", json({ email, password }));
  if (status === 401) throw new AuthError(LOGIN_FAILED, status);
  if (!ok) throw errorOf(status, body);
}

export async function register(email: string, password: string): Promise<void> {
  const { status, ok, body } = await call("/api/auth/register", json({ email, password }));
  if (status === 409) throw new AuthError(EMAIL_TAKEN, status);
  if (!ok) throw errorOf(status, body);
}

export async function logout(): Promise<void> {
  await call("/api/auth/logout", { method: "POST" });
}

/** The logged-in citizen's cases, newest first. */
export async function myCases(): Promise<Case[]> {
  const { status, ok, body } = await call("/api/me/cases");
  if (!ok || !Array.isArray(body)) throw errorOf(status, ok ? {} : body);
  return body as Case[];
}

/** Moves the guest's case (its key is this browser's cookie) into the logged-in account. */
export async function claimCase(id: string): Promise<void> {
  const { status, ok, body } = await call(`/api/cases/${encodeURIComponent(id)}/claim`, {
    method: "POST",
  });
  // 409: it is already in this account, which is what was asked for.
  if (!ok && !(status === 409 && body.reason === "ALREADY_OWNED")) throw errorOf(status, body);
}

/** Every case that needs attention, oldest first (staff only). */
export async function needsAttention(): Promise<NeedsAttentionCase[]> {
  const { status, ok, body } = await call("/api/staff/cases/needs-attention");
  if (!ok || !Array.isArray(body)) throw errorOf(status, ok ? {} : body);
  return body as NeedsAttentionCase[];
}

/** "Skicka igen": the case becomes SUBMITTED, with all automatic attempts again. */
export async function resend(id: string): Promise<Case> {
  const { status, ok, body } = await call(
    `/api/staff/cases/${encodeURIComponent(id)}/resend`,
    { method: "POST" },
  );
  if (!ok) throw errorOf(status, body);
  return body as unknown as Case;
}
