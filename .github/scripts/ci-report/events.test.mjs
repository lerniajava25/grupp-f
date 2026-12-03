// Which PRs to refresh for each trigger. Resolving a conversation has no GitHub Actions event, so a
// schedule and manual runs refresh every open PR; a push to main does too (PRs may now be behind).
import { test } from "node:test";
import assert from "node:assert/strict";
import { refreshTargets } from "./events.mjs";

const run = (event, extra = {}) => ({
  workflow_run: { event, head_sha: "a".repeat(40), head_branch: "feature/x", pull_requests: [{ number: 7 }], ...extra },
  repository: { default_branch: "main" },
});

test("check workflows on a PR refresh that PR, skipping stale runs", () => {
  for (const event of ["pull_request", "pull_request_target"]) {
    assert.deepEqual(refreshTargets("workflow_run", run(event)), { mode: "single", number: 7, headSha: "a".repeat(40), staleCheck: true });
  }
});

test("review activity refreshes that PR without a stale-commit check", () => {
  for (const event of ["pull_request_review", "pull_request_review_comment"]) {
    assert.deepEqual(refreshTargets("workflow_run", run(event)), { mode: "single", number: 7, headSha: "a".repeat(40), staleCheck: false });
  }
});

test("a PR without pull_requests (fork) is found by its head commit", () => {
  assert.deepEqual(refreshTargets("workflow_run", run("pull_request", { pull_requests: [] })), {
    mode: "single",
    number: undefined,
    headSha: "a".repeat(40),
    staleCheck: true,
  });
});

test("a push to the default branch refreshes all open PRs (they may now be behind)", () => {
  assert.deepEqual(refreshTargets("workflow_run", run("push", { head_branch: "main", pull_requests: [] })), { mode: "all" });
});

test("pushes to other branches and other events are ignored", () => {
  assert.deepEqual(refreshTargets("workflow_run", run("push", { head_branch: "feature/x" })), { mode: "skip" });
  assert.deepEqual(refreshTargets("workflow_run", run("schedule")), { mode: "skip" });
  assert.deepEqual(refreshTargets("workflow_run", run("workflow_dispatch", { head_branch: "main" })), { mode: "skip" });
});

test("schedule and manual runs refresh all open PRs", () => {
  assert.deepEqual(refreshTargets("schedule", {}), { mode: "all" });
  assert.deepEqual(refreshTargets("workflow_dispatch", {}), { mode: "all" });
});
