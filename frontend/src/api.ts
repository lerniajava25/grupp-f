// The backend API: docs/api-images.md, docs/api-municipalities.md and docs/api-cases.md.
import { withCsrf } from "./csrf";
import { isRecipient } from "./recipient";
import type { Recipient } from "./recipient";

export type Position = { latitude: number; longitude: number };
export type DevicePosition = Position & { accuracyMeters: number };

export type Analysis = {
  objectKey: string;
  capturedAt: string | null;
  location: {
    source: "EXIF" | "DEVICE" | "NONE";
    latitude: number | null;
    longitude: number | null;
    accuracyMeters: number | null;
  };
  suggestion: {
    title: string;
    description: string;
    category: string;
    isIssue: boolean;
  } | null;
};

const MAX_BYTES = 10 * 1024 * 1024;
const TOO_LARGE = "Bilden är för stor. Den får vara högst 10 MB. Välj en mindre bild.";
const WRONG_TYPE = "Filtypen stöds inte. Välj en bild i formatet JPEG, PNG, WebP eller HEIC.";
const UNREADABLE = "Bilden gick inte att läsa. Ta en ny bild eller välj en annan.";
const HEIC = "HEIC-bilder kan inte tas emot just nu. Välj en JPEG-bild eller försök igen senare.";
export const OFFLINE = "Ingen kontakt med servern. Kontrollera din uppkoppling och försök igen.";
export const SERVER = "Något gick fel hos oss. Försök igen om en stund.";
/** The rate limit's 429 (docs/security.md). */
export const TOO_MANY = "För många försök, vänta en stund";
/** 422: the AI saw a recognisable face or a readable licence plate (docs/api-images.md). */
export const REJECTED =
  "Bilden visar en person eller en registreringsskylt. Ta en ny bild utan dem och försök igen.";

/** An error with a Swedish message for the user. Never contains anything from the server. */
export class ApiError extends Error {
  readonly canRetry: boolean;

  constructor(message: string, canRetry: boolean) {
    super(message);
    this.canRetry = canRetry;
  }
}

/** The image was refused and is not stored: the user has to choose a new one. */
export class ImageRejectedError extends ApiError {
  constructor() {
    super(REJECTED, false);
  }
}

/** The response with its JSON body, or null as body if it is not JSON (e.g. Nginx's error pages). */
async function post(url: string, init: RequestInit) {
  let response: Response;
  let text: string;
  try {
    response = await fetch(url, withCsrf({ ...init, method: "POST" }));
    text = await response.text();
  } catch {
    throw new ApiError(OFFLINE, true);
  }
  let body: unknown = null;
  try {
    body = JSON.parse(text);
  } catch {
    // Not JSON: the status decides.
  }
  return { status: response.status, ok: response.ok, body };
}

function imageError(status: number, body: unknown): ApiError {
  const problem = (body ?? {}) as { title?: string; reason?: string };
  if (status === 413) return new ApiError(TOO_LARGE, false);
  if (status === 429) return new ApiError(TOO_MANY, true);
  if (status === 422) return new ImageRejectedError();
  if (status === 400) {
    const wrongType = ["UNSUPPORTED_TYPE", "CONTENT_MISMATCH"].includes(problem.reason ?? "");
    return new ApiError(wrongType ? WRONG_TYPE : UNREADABLE, false);
  }
  if (status === 503 && problem.title?.startsWith("HEIC")) return new ApiError(HEIC, false);
  return new ApiError(SERVER, true);
}

/** Uploads the image. The backend decides if the device's position can be used. */
export async function analyzeImage(
  file: File,
  device: DevicePosition | null,
  signal: AbortSignal,
): Promise<Analysis> {
  if (file.size > MAX_BYTES) throw new ApiError(TOO_LARGE, false);
  const form = new FormData();
  form.append("file", file);
  if (device) {
    form.append("latitude", String(device.latitude));
    form.append("longitude", String(device.longitude));
    form.append("accuracyMeters", String(device.accuracyMeters));
  }
  const { status, ok, body } = await post("/api/images/analyze", { body: form, signal });
  if (!ok || !body) throw imageError(status, body);
  return body as Analysis;
}

/**
 * "Kör AI igen": a new suggestion for an image that is already stored, without a new upload. Null
 * when the AI did not answer. Throws {@link ImageRejectedError} if the AI now sees a person or a
 * licence plate (the image is then deleted).
 */
export async function suggestAgain(
  objectKey: string,
  signal: AbortSignal,
): Promise<Analysis["suggestion"]> {
  const url = `/api/images/${encodeURIComponent(objectKey)}/suggestion`;
  const { status, ok, body } = await post(url, { signal });
  if (!ok || !body) throw imageError(status, body);
  return (body as { suggestion: Analysis["suggestion"] }).suggestion ?? null;
}

/** The name of the municipality at the position, or null if there is none. */
export async function findMunicipality(
  { latitude, longitude }: Position,
  signal: AbortSignal,
): Promise<string | null> {
  const { status, ok, body } = await post("/api/municipalities/lookup", {
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ latitude, longitude }),
    signal,
  });
  if (status === 404 && body) return null;
  if (!ok || !body) throw new ApiError(SERVER, true);
  return (body as { name: string }).name;
}

/**
 * Who a case with this category at this position goes to (docs/api-cases.md). Null if it cannot be
 * told, for any reason: the municipality is then shown, as without road data.
 */
export async function findRecipient(
  { latitude, longitude }: Position,
  category: string,
  signal: AbortSignal,
): Promise<Recipient | null> {
  try {
    const { ok, body } = await post("/api/recipients/lookup", {
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ latitude, longitude, category }),
      signal,
    });
    return ok && isRecipient(body) ? body : null;
  } catch {
    return null;
  }
}
