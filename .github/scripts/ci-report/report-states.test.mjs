// Every PR always gets the sticky comment: green, pending or failure.
import { test } from "node:test";
import assert from "node:assert/strict";
import { REQUIRED_CHECKS, overallState, decideAction } from "./checks.mjs";
import { MARKER, GREEN_TEXT, renderComment } from "./report.mjs";

const pr = { number: 7, branch: "feature/x", headSha: "abcdef1234567" };
const checks = (states) =>
  REQUIRED_CHECKS.map((name) => ({
    name,
    state: states[name] ?? "success",
    url: `https://github.com/o/r/actions/runs/1/job/${name}`,
    findings: [],
  }));

test("all checks green and no comment yet: create a comment with exactly the green text", () => {
  const all = checks({});
  assert.equal(overallState(all), "success");
  assert.equal(decideAction(overallState(all), false), "create");
  const body = renderComment({ pr, checks: all });
  assert.equal(body, `${MARKER}\n${GREEN_TEXT}\n`);
  assert.equal(body.replace(MARKER, "").trim(), "✅ Allt grönt – klicka Squash and merge");
});

test("checks still running: create the pending message listing done and pending checks", () => {
  const some = checks({ codeql: "pending", "test-guard": "pending" });
  assert.equal(overallState(some), "pending");
  assert.equal(decideAction(overallState(some), false), "create");
  const body = renderComment({ pr, checks: some });
  assert.ok(body.startsWith(MARKER));
  assert.match(body, /⏳ Kontrollerna körs…/);
  assert.match(body, /\*\*Klara:\*\* `ci`, `frontend`, `gitleaks`/);
  assert.match(body, /\*\*Väntar på:\*\* `codeql`, `test-guard`/);
  assert.ok(!body.includes(GREEN_TEXT), "never green while anything is pending");
  assert.ok(!body.includes("```text"), "no agent prompt without failures");
});

test("one required check missing (never started): not green, listed as waiting", () => {
  const missing = checks({ "test-guard": "missing" });
  assert.equal(overallState(missing), "pending");
  const body = renderComment({ pr, checks: missing });
  assert.ok(!body.includes(GREEN_TEXT));
  assert.match(body, /⏳ Kontrollerna körs…/);
  assert.match(body, /\*\*Väntar på:\*\* `test-guard`/);
  assert.match(body, /\*\*Klara:\*\* `ci`, `frontend`, `codeql`, `gitleaks`/);
});
