// Spring Security's CSRF token (docs/api-accounts.md): the backend sets the readable cookie
// XSRF-TOKEN, and every unsafe request sends its current value as X-XSRF-TOKEN. Read at the moment
// of the request, never kept: it changes at login, registration and logout.

const COOKIE = "XSRF-TOKEN";
const SAFE = new Set(["GET", "HEAD", "OPTIONS", "TRACE"]);

/** The token, or null before the backend has set it. */
export function csrfToken(): string | null {
  for (const cookie of document.cookie.split(";")) {
    const [name, ...value] = cookie.trim().split("=");
    if (name === COOKIE) return decodeURIComponent(value.join("="));
  }
  return null;
}

/**
 * The request with the token added, if it is an unsafe one and there is a token. Without a token
 * the request goes as before: anonymous reporting needs none.
 */
export function withCsrf(init: RequestInit = {}): RequestInit {
  const token = csrfToken();
  if (!token || SAFE.has((init.method ?? "GET").toUpperCase())) return init;
  const headers = { ...(init.headers as Record<string, string> | undefined), "X-XSRF-TOKEN": token };
  return { ...init, headers };
}
