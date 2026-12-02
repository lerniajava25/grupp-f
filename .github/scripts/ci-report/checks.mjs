// Which checks gate a merge, and what the sticky comment should do about their state.

/** The required status checks (job names). Keep in sync with the ruleset for main. */
export const REQUIRED_CHECKS = ["ci", "frontend", "codeql", "gitleaks", "test-guard", "migration-guard"];

const FAILED = new Set(["failure", "timed_out", "cancelled", "action_required", "startup_failure", "stale"]);

/** Latest check run per required check -> { name, state, url, jobId }. */
export function summarizeCheckRuns(checkRuns) {
  return REQUIRED_CHECKS.map((name) => {
    const latest = checkRuns
      .filter((r) => r.name === name)
      .sort((a, b) => String(a.started_at).localeCompare(String(b.started_at)) || a.id - b.id)
      .pop();
    if (!latest) return { name, state: "missing" };
    let state = "success";
    if (latest.status !== "completed") state = "pending";
    else if (FAILED.has(latest.conclusion)) state = "failure";
    return { name, state, url: latest.html_url, jobId: latest.id };
  });
}

/** failure > pending (incl. missing) > success */
export function overallState(checks) {
  if (checks.some((c) => c.state === "failure")) return "failure";
  if (checks.some((c) => c.state !== "success")) return "pending";
  return "success";
}

/** Every PR gets exactly one sticky comment: created on the first run, then only updated. */
export function decideAction(overall, hasExisting) {
  return hasExisting ? "update" : "create";
}

// ---------------------------------------------------------------- code scanning check

/** GitHub's code scanning result check, required by the ruleset next to the six jobs. */
export const CODE_SCANNING_CHECK = { name: "CodeQL", app: "github-advanced-security" };

// Same as GitHub's merge gate: neutral and skipped do not block.
const CODE_SCANNING_PASSED = new Set(["success", "neutral", "skipped"]);

/** The code scanning check -> { name, state, url, codeScanning, title }. */
export function summarizeCodeScanning(checkRuns) {
  const latest = checkRuns
    .filter((r) => r.name === CODE_SCANNING_CHECK.name && r.app?.slug === CODE_SCANNING_CHECK.app)
    .sort((a, b) => String(a.started_at).localeCompare(String(b.started_at)) || a.id - b.id)
    .pop();
  const base = { name: CODE_SCANNING_CHECK.name, codeScanning: true };
  if (!latest) return { ...base, state: "missing" };
  let state = "pending";
  if (latest.status === "completed" && CODE_SCANNING_PASSED.has(latest.conclusion)) state = "success";
  else if (latest.status === "completed" && latest.conclusion === "failure") state = "failure";
  return { ...base, state, url: latest.html_url, title: latest.output?.title ?? "" };
}

/** All checks the ruleset requires: the six jobs plus code scanning. */
export function summarizeRequiredChecks(checkRuns) {
  return [...summarizeCheckRuns(checkRuns), summarizeCodeScanning(checkRuns)];
}

/** The code scanning result arrives after the codeql job; wait for it once that job is done. */
export function shouldWaitForCodeScanning(checks) {
  const codeqlJob = checks.find((c) => c.name === "codeql" && !c.codeScanning);
  const codeScanning = checks.find((c) => c.codeScanning);
  return Boolean(
    codeqlJob &&
      codeScanning &&
      (codeqlJob.state === "success" || codeqlJob.state === "failure") &&
      (codeScanning.state === "pending" || codeScanning.state === "missing"),
  );
}

/** A failed code scanning check has no job log; explain it from the check's title. */
export function codeScanningFinding(check) {
  const title = check.title || "Code scanning hittade nya larm";
  return {
    check: check.name,
    kind: "code-scanning",
    title: "Code scanning (CodeQL) – nya larm",
    explanation: `GitHubs code scanning-kontroll misslyckades: ${"`"}${title.replace(/`/g, "'")}${"`"}. Den jämför PR:ens CodeQL-larm mot main.`,
    fix:
      "Öppna kontrollen (länken ovan) eller Security → Code scanning, läs varje larm och rätta koden. " +
      "Stäng eller avfärda inte larm för att få grönt.",
    prompt: `GitHub code scanning (CodeQL) reports: ${title}. Open the CodeQL check / Security → Code scanning, fix every alert in the code; do not dismiss alerts.`,
    details: [],
  };
}
