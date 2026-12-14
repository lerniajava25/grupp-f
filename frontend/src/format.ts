const swedish = new Intl.DateTimeFormat("sv-SE", {
  dateStyle: "full",
  timeStyle: "short",
  timeZone: "UTC",
});

/**
 * "2026-11-20T14:30" → "fredag 20 november 2026 kl. 14:30", or "" if it is not a time. The value has
 * no time zone (it is the camera's clock), so it is read and written as UTC to stay unchanged.
 */
export function formatDateTime(local: string): string {
  const date = new Date(`${local}Z`);
  return Number.isNaN(date.getTime()) ? "" : swedish.format(date);
}
