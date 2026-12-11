// Which pull requests a ci-report run should refresh, per triggering event.
//
// - Check workflows on a PR (pull_request / pull_request_target via workflow_run): that PR; a run for an
//   older commit is skipped (staleCheck).
// - Review activity (review-events workflow, via workflow_run): that PR. Its head_sha can be a merge
//   commit, so no stale check.
// - A push to the default branch: every open PR (they may now be behind or conflicting). The ci-report
//   workflow runs on that push directly (no stale "✅ Allt grönt" while main's checks run) and again
//   when main's check workflows finish (via workflow_run), when GitHub has settled mergeability.
// - schedule / workflow_dispatch: every open PR. Resolving a review conversation has no GitHub Actions
//   event, and pull_request workflows do not run while a PR has merge conflicts, so the schedule is
//   what eventually refreshes those comments.

const CHECK_EVENTS = new Set(["pull_request", "pull_request_target"]);
const REVIEW_EVENTS = new Set(["pull_request_review", "pull_request_review_comment"]);

export function refreshTargets(eventName, payload) {
  if (eventName === "schedule" || eventName === "workflow_dispatch") return { mode: "all" };
  if (eventName === "push") {
    const main = payload?.repository?.default_branch;
    return main && payload?.ref === `refs/heads/${main}` ? { mode: "all" } : { mode: "skip" };
  }
  if (eventName !== "workflow_run") return { mode: "skip" };
  const run = payload?.workflow_run ?? {};
  if (run.event === "push") {
    return run.head_branch && run.head_branch === payload?.repository?.default_branch ? { mode: "all" } : { mode: "skip" };
  }
  const single = (staleCheck) => ({ mode: "single", number: run.pull_requests?.[0]?.number, headSha: run.head_sha, staleCheck });
  if (CHECK_EVENTS.has(run.event)) return single(true);
  if (REVIEW_EVENTS.has(run.event)) return single(false);
  return { mode: "skip" };
}
