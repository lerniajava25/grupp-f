// The case API: docs/api-cases.md. Messages for the user are Swedish and never contain the
// server's detail or its JSON.
import { ApiError, OFFLINE, SERVER, TOO_MANY } from "./api";
import { withCsrf } from "./csrf";
import type { Recipient } from "./recipient";

/** Who reports the case. Phone and address are optional: blank means not given. */
export type Reporter = {
  firstName: string;
  lastName: string;
  email: string;
  phone: string;
  address: string;
};

export type CaseDraft = {
  title: string;
  category: string;
  description: string;
  latitude: number;
  longitude: number;
  imageKey: string;
  reporter: Reporter;
};

export type CaseStatus = "DRAFT" | "SUBMITTED" | "DELIVERY_FAILED" | "SENT" | "NEEDS_ATTENTION";

/** A case as the backend returns it: never with the reporter. */
export type Case = Omit<CaseDraft, "reporter"> & {
  id: string;
  status: CaseStatus;
  createdAt: string;
  municipality: { code: string; name: string } | null;
  /** Who it is sent to: Trafikverket for a road case on a state road, else the municipality. */
  recipient?: Recipient | null;
};

/** After these nothing more happens by itself, so there is nothing more to wait for. */
export const FINAL_STATUSES: ReadonlySet<CaseStatus> = new Set(["SENT", "NEEDS_ATTENTION"]);

// "What each status means to the user" in docs/api-cases.md, for the recipient ("kommunen").
const STATUS_TEXTS: Record<CaseStatus, (recipient: string) => string> = {
  DRAFT: () => "Inte skickat än",
  SUBMITTED: () => "Mottaget",
  DELIVERY_FAILED: (recipient) =>
    `Mottaget. Leveransen till ${recipient} dröjer, och vi försöker igen automatiskt.`,
  SENT: (recipient) => `Skickat till ${recipient}`,
  NEEDS_ATTENTION: () => "Mottaget. Vi hanterar leveransen manuellt.",
};

/** The status for the user; a case on a state road is sent to Trafikverket, not the municipality. */
export const statusText = (status: CaseStatus, toTrafikverket = false) =>
  STATUS_TEXTS[status](toTrafikverket ? "Trafikverket" : "kommunen");

const NO_MUNICIPALITY =
  "Platsen ligger inte i någon svensk kommun. Välj en plats i Sverige eller i svenska kustvatten.";

// One text per field in the 400 "Ogiltigt ärende", following the rules in docs/api-cases.md.
const FIELD_TEXTS: Record<string, string> = {
  title: "Rubrik: fyll i en rubrik på högst 100 tecken.",
  category: "Kategori: välj en kategori i listan.",
  description: "Beskrivning: fyll i en beskrivning på högst 1000 tecken.",
  position: "Plats: välj platsen på kartan.",
  imageKey: "Bild: ta ett nytt foto eller välj bilden igen.",
  reporter: "Dina uppgifter: fyll i förnamn, efternamn och e-post.",
  "reporter.address": "Adress: högst 200 tecken, på en rad.",
  "reporter.email": "E-post: fyll i en e-postadress, till exempel namn@exempel.se.",
  "reporter.firstName": "Förnamn: fyll i ditt förnamn, högst 100 tecken.",
  "reporter.lastName": "Efternamn: fyll i ditt efternamn, högst 100 tecken.",
  "reporter.phone": "Telefon: bara siffror, mellanslag, +, - och parenteser, 5–30 tecken.",
};

// The email verification (docs/api-cases.md): one text per "reason" of the backend's problem.
const WRONG_CODE = "Fel kod. Kontrollera koden i mejlet och försök igen.";
const CODE_EXPIRED = "Koden har gått ut. Skicka en ny kod.";
const TOO_MANY_ATTEMPTS = "För många felaktiga försök. Skicka en ny kod.";
const CODE_FORMAT = "Skriv in de sex siffrorna från mejlet.";
const CODE_MAIL_FAILED = "Koden kunde inte skickas. Försök igen om en stund.";

function tooManyCodeMails(retryAfter: string | null): string {
  const seconds = Number(retryAfter);
  const minutes = Number.isFinite(seconds) && seconds > 0 ? Math.ceil(seconds / 60) : 10;
  return `Du har fått tre koder på kort tid. Vänta ${minutes} ${
    minutes === 1 ? "minut" : "minuter"
  } och försök igen.`;
}

/** An error with a Swedish message, and for invalid fields one Swedish line per field. */
export class CaseError extends ApiError {
  readonly fields: string[];
  /** The code no longer works: the user has to ask for a new one. */
  readonly needsNewCode: boolean;

  constructor(message: string, canRetry: boolean, fields: string[] = [], needsNewCode = false) {
    super(message, canRetry);
    this.fields = fields;
    this.needsNewCode = needsNewCode;
  }
}

type Problem = { title?: unknown; fields?: unknown; currentStatus?: unknown; reason?: unknown };

function invalidFields(fields: string[]): CaseError {
  const noMunicipality = fields.includes("latitude") && fields.includes("longitude");
  const isPosition = (field: string) => field === "latitude" || field === "longitude";
  const names = fields.map((field) => (isPosition(field) ? "position" : field));
  const lines = [...new Set(names)]
    .filter((name) => !(noMunicipality && name === "position"))
    .map((name) => FIELD_TEXTS[name])
    .filter((line) => line !== undefined);
  return new CaseError(noMunicipality ? NO_MUNICIPALITY : "Ogiltigt ärende", false, lines);
}

function errorOf(status: number, body: unknown, retryAfter: string | null = null): CaseError {
  const problem = (body ?? {}) as Problem;
  switch (problem.reason) {
    case "WRONG_CODE":
      return new CaseError(WRONG_CODE, false);
    case "CODE_EXPIRED":
      return new CaseError(CODE_EXPIRED, false, [], true);
    case "TOO_MANY_ATTEMPTS":
      return new CaseError(TOO_MANY_ATTEMPTS, false, [], true);
    case "TOO_MANY_CODE_MAILS":
      return new CaseError(tooManyCodeMails(retryAfter), true);
    case "CODE_MAIL_FAILED":
      return new CaseError(CODE_MAIL_FAILED, true);
  }
  if (status === 429) return new CaseError(TOO_MANY, true);
  if (status >= 500 || typeof problem.title !== "string") return new CaseError(SERVER, true);
  if (status === 400 && Array.isArray(problem.fields)) {
    return invalidFields(problem.fields.filter((field) => typeof field === "string"));
  }
  return new CaseError(problem.title, false);
}

async function request(url: string, init: RequestInit = {}) {
  let response: Response;
  let text: string;
  try {
    response = await fetch(url, withCsrf(init));
    text = await response.text();
  } catch {
    throw new CaseError(OFFLINE, true);
  }
  let body: unknown = null;
  try {
    body = JSON.parse(text);
  } catch {
    // Not JSON (e.g. Nginx's error pages): the status decides.
  }
  return {
    status: response.status,
    ok: response.ok,
    body,
    retryAfter: response.headers.get("Retry-After"),
  };
}

async function caseFrom(url: string, init?: RequestInit): Promise<Case> {
  const { status, ok, body } = await request(url, init);
  if (!ok || !body) throw errorOf(status, body);
  return body as Case;
}

const optional = (value: string) => value.trim() || null;

/** Creates the case as a draft, with its reporter. */
export function createCase(draft: CaseDraft): Promise<Case> {
  const { title, category, description, latitude, longitude, imageKey, reporter } = draft;
  return caseFrom("/api/cases", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      title,
      category,
      description,
      latitude,
      longitude,
      imageKey,
      reporter: {
        firstName: reporter.firstName.trim(),
        lastName: reporter.lastName.trim(),
        email: reporter.email.trim(),
        phone: optional(reporter.phone),
        address: optional(reporter.address),
      },
    }),
  });
}

/** Mails a six-digit code to the case's reporter. */
export async function requestCode(id: string): Promise<void> {
  const { status, ok, body, retryAfter } = await request(
    `/api/cases/${encodeURIComponent(id)}/verification`,
    { method: "POST" },
  );
  if (!ok) throw errorOf(status, body, retryAfter);
}

/**
 * Confirms the code, which submits the case. Pressing again is safe: a 409 for a case that is no
 * longer a draft means an earlier press arrived, so the case is read instead.
 */
export async function confirmCode(id: string, code: string): Promise<Case> {
  const { status, ok, body } = await request(
    `/api/cases/${encodeURIComponent(id)}/verification/confirm`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code: code.replace(/\s/g, "") }),
    },
  );
  if (ok && body) return body as Case;
  if (status === 400 && Array.isArray((body as Problem | null)?.fields)) {
    throw new CaseError(CODE_FORMAT, false);
  }
  const currentStatus = (body as Problem | null)?.currentStatus;
  if (status === 409 && typeof currentStatus === "string" && currentStatus !== "DRAFT") {
    return getCase(id);
  }
  throw errorOf(status, body);
}

/** Reads one case. */
export function getCase(id: string): Promise<Case> {
  return caseFrom(`/api/cases/${encodeURIComponent(id)}`);
}

/**
 * Approves the case. Pressing again is safe: a 409 for a case that is no longer a draft means an
 * earlier press arrived, so the case is read instead.
 */
export async function submitCase(id: string): Promise<Case> {
  const { status, ok, body } = await request(`/api/cases/${encodeURIComponent(id)}/submit`, {
    method: "POST",
  });
  if (ok && body) return body as Case;
  const currentStatus = (body as Problem | null)?.currentStatus;
  if (status === 409 && typeof currentStatus === "string" && currentStatus !== "DRAFT") {
    return getCase(id);
  }
  throw errorOf(status, body);
}
