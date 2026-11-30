// Which checks gate a merge, and what the sticky comment should do about their state.

/** The required status checks (job names). Keep in sync with the ruleset for main. */
export const REQUIRED_CHECKS = ["ci", "frontend", "codeql", "gitleaks", "test-guard"];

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

/** One sticky comment: created on the first failure, then only updated. */
export function decideAction(overall, hasExisting) {
  if (hasExisting) return "update";
  return overall === "failure" ? "create" : "none";
}
