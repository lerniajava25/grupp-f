import { test } from "node:test";
import assert from "node:assert/strict";
import { REQUIRED_CHECKS, summarizeCheckRuns, overallState, decideAction } from "./checks.mjs";

const run = (id, name, status, conclusion, started = "2026-11-30T10:00:00Z") => ({
  id,
  name,
  status,
  conclusion,
  started_at: started,
  html_url: `https://github.com/o/r/actions/runs/1/job/${id}`,
});

test("required checks are the six merge gates", () => {
  assert.deepEqual(REQUIRED_CHECKS, ["ci", "frontend", "codeql", "gitleaks", "test-guard", "migration-guard"]);
});

test("summarizeCheckRuns maps every required check and ignores others", () => {
  const checks = summarizeCheckRuns([
    run(1, "ci", "completed", "failure"),
    run(2, "frontend", "completed", "success"),
    run(3, "codeql", "in_progress", null),
    run(4, "gitleaks", "completed", "success"),
    run(5, "CodeQL", "completed", "success"),
    run(6, "CodeRabbit", "completed", "skipped"),
  ]);
  assert.deepEqual(
    checks.map((c) => [c.name, c.state]),
    [
      ["ci", "failure"],
      ["frontend", "success"],
      ["codeql", "pending"],
      ["gitleaks", "success"],
      ["test-guard", "missing"],
      ["migration-guard", "missing"],
    ],
  );
  assert.equal(checks[0].jobId, 1);
  assert.match(checks[0].url, /job\/1$/);
});

test("summarizeCheckRuns uses the latest run when a check was re-run", () => {
  const [ci] = summarizeCheckRuns([
    run(10, "ci", "completed", "failure", "2026-11-30T10:00:00Z"),
    run(11, "ci", "completed", "success", "2026-11-30T11:00:00Z"),
  ]);
  assert.equal(ci.state, "success");
  assert.equal(ci.jobId, 11);
});

test("timed out / cancelled / action_required count as failures; skipped/neutral as success", () => {
  const states = summarizeCheckRuns([
    run(1, "ci", "completed", "timed_out"),
    run(2, "frontend", "completed", "skipped"),
    run(3, "codeql", "completed", "cancelled"),
    run(4, "gitleaks", "completed", "neutral"),
    run(5, "test-guard", "completed", "action_required"),
    run(6, "migration-guard", "completed", "failure"),
  ]).map((c) => c.state);
  assert.deepEqual(states, ["failure", "success", "failure", "success", "failure", "failure"]);
});

test("overallState: failure beats pending beats success", () => {
  const s = (...states) => states.map((state, i) => ({ name: REQUIRED_CHECKS[i], state }));
  assert.equal(overallState(s("success", "pending", "failure", "success", "success")), "failure");
  assert.equal(overallState(s("success", "pending", "success", "success", "missing")), "pending");
  assert.equal(overallState(s("success", "success", "success", "success", "success")), "success");
});

test("decideAction: every PR gets one sticky comment (created once, then updated)", () => {
  assert.equal(decideAction("failure", false), "create");
  assert.equal(decideAction("failure", true), "update");
  assert.equal(decideAction("pending", true), "update");
  assert.equal(decideAction("pending", false), "create");
  assert.equal(decideAction("success", true), "update");
  assert.equal(decideAction("success", false), "create");
});
