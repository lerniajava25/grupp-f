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

const moment = new Intl.DateTimeFormat("sv-SE", {
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  timeZone: "Europe/Stockholm",
});
const day = new Intl.DateTimeFormat("sv-SE", {
  day: "numeric",
  month: "short",
  year: "numeric",
  timeZone: "Europe/Stockholm",
});

/** A moment from the backend (ISO, UTC) in Swedish time: "16 dec. 2026 14:12". */
export const formatMoment = (iso: string) => moment.format(new Date(iso));

/** Only the day: "16 dec. 2026". */
export const formatDay = (iso: string) => day.format(new Date(iso));
