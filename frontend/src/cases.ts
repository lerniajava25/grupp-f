// The case API: docs/api-cases.md. Messages for the user are Swedish and never contain the
// server's detail or its JSON.
import { ApiError, OFFLINE, SERVER, TOO_MANY } from "./api";

export type CaseDraft = {
  title: string;
  category: string;
  description: string;
  latitude: number;
  longitude: number;
  imageKey: string;
};

export type CaseStatus = "DRAFT" | "SUBMITTED" | "DELIVERY_FAILED" | "SENT" | "NEEDS_ATTENTION";

export type Case = CaseDraft & {
  id: string;
  status: CaseStatus;
  createdAt: string;
  municipality: { code: string; name: string } | null;
};

/** After these nothing more happens by itself, so there is nothing more to wait for. */
export const FINAL_STATUSES: ReadonlySet<CaseStatus> = new Set(["SENT", "NEEDS_ATTENTION"]);

// "What each status means to the user" in docs/api-cases.md.
const STATUS_TEXTS: Record<CaseStatus, string> = {
  DRAFT: "Inte skickat än",
  SUBMITTED: "Mottaget",
  DELIVERY_FAILED: "Mottaget. Leveransen till kommunen dröjer, och vi försöker igen automatiskt.",
  SENT: "Skickat till kommunen",
  NEEDS_ATTENTION: "Mottaget. Vi hanterar leveransen manuellt.",
};

export const statusText = (status: CaseStatus) => STATUS_TEXTS[status];

const NO_MUNICIPALITY =
  "Platsen ligger inte i någon svensk kommun. Välj en plats i Sverige eller i svenska kustvatten.";

// One text per field in the 400 "Ogiltigt ärende", following the rules in docs/api-cases.md.
const FIELD_TEXTS: Record<string, string> = {
  title: "Rubrik: fyll i en rubrik på högst 100 tecken.",
  category: "Kategori: välj en kategori i listan.",
  description: "Beskrivning: fyll i en beskrivning på högst 1000 tecken.",
  position: "Plats: välj platsen på kartan.",
  imageKey: "Bild: ta ett nytt foto eller välj bilden igen.",
};

/** An error with a Swedish message, and for invalid fields one Swedish line per field. */
export class CaseError extends ApiError {
  readonly fields: string[];

  constructor(message: string, canRetry: boolean, fields: string[] = []) {
    super(message, canRetry);
    this.fields = fields;
  }
}

type Problem = { title?: unknown; fields?: unknown; currentStatus?: unknown };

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

function errorOf(status: number, body: unknown): CaseError {
  const problem = (body ?? {}) as Problem;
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
    response = await fetch(url, init);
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
  return { status: response.status, ok: response.ok, body };
}

async function caseFrom(url: string, init?: RequestInit): Promise<Case> {
  const { status, ok, body } = await request(url, init);
  if (!ok || !body) throw errorOf(status, body);
  return body as Case;
}

/** Creates the case as a draft. */
export function createCase(draft: CaseDraft): Promise<Case> {
  const { title, category, description, latitude, longitude, imageKey } = draft;
  return caseFrom("/api/cases", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ title, category, description, latitude, longitude, imageKey }),
  });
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
