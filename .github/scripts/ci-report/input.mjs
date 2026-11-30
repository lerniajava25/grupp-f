// Validation for values read from the workflow_run event file before they reach any API URL.

/** A pull request number: a positive safe integer, given as a number or a digit-only string. */
export function toPrNumber(value) {
  const ok =
    (typeof value === "number" && Number.isSafeInteger(value) && value > 0) ||
    (typeof value === "string" && /^[1-9]\d{0,9}$/.test(value));
  if (!ok) throw new Error(`Invalid PR number from event: ${JSON.stringify(value)}`);
  return Number(value);
}

/** A full commit SHA: exactly 40 lowercase hex characters. */
export function toCommitSha(value) {
  if (typeof value !== "string" || !/^[0-9a-f]{40}$/.test(value)) {
    throw new Error(`Invalid commit SHA from event: ${JSON.stringify(value)}`);
  }
  return value;
}
