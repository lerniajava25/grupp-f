// GitHub's code scanning check ("CodeQL" from the github-advanced-security app) is required by the
// ruleset, so ci-report must wait for it too. Shapes follow the real check-runs API.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  CODE_SCANNING_CHECK,
  summarizeCodeScanning,
  summarizeRequiredChecks,
  overallState,
  shouldWaitForCodeScanning,
  codeScanningFinding,
} from "./checks.mjs";
import { MARKER, GREEN_TEXT, renderComment } from "./report.mjs";

const codeScanningRun = (status, conclusion, title = "1 configuration not found") => ({
  id: 142072676819,
  name: "CodeQL",
  status,
  conclusion,
  started_at: "2026-11-30T18:15:43Z",
  html_url: "https://github.com/lerniajava25/grupp-f/runs/142072676819",
  app: { slug: "github-advanced-security" },
  output: { title, summary: "**Warning**: Code scanning cannot determine the alerts introduced by this pull request" },
});
const job = (id, name, conclusion = "success", status = "completed") => ({
  id,
  name,
  status,
  conclusion,
  started_at: "2026-11-30T18:13:45Z",
  html_url: `https://github.com/o/r/actions/runs/1/job/${id}`,
  app: { slug: "github-actions" },
});
const allJobs = (overrides = {}) =>
  ["ci", "frontend", "codeql", "gitleaks", "test-guard", "migration-guard"].map((name, i) => {
    const [conclusion, status] = overrides[name] ?? ["success", "completed"];
    return job(i + 1, name, conclusion, status);
  });

test("the code scanning check is 'CodeQL' from the github-advanced-security app", () => {
  assert.deepEqual(CODE_SCANNING_CHECK, { name: "CodeQL", app: "github-advanced-security" });
});

test("neutral, skipped and success count as passed (like GitHub's merge gate)", () => {
  for (const conclusion of ["neutral", "skipped", "success"]) {
    assert.equal(summarizeCodeScanning([codeScanningRun("completed", conclusion)]).state, "success", conclusion);
  }
});

test("failure counts as failed; anything else is pending", () => {
  assert.equal(summarizeCodeScanning([codeScanningRun("completed", "failure")]).state, "failure");
  for (const [status, conclusion] of [["in_progress", null], ["queued", null], ["completed", "cancelled"], ["completed", "action_required"]]) {
    assert.equal(summarizeCodeScanning([codeScanningRun(status, conclusion)]).state, "pending", `${status}/${conclusion}`);
  }
});

test("missing code scanning check is 'missing' and never green", () => {
  const cs = summarizeCodeScanning(allJobs());
  assert.equal(cs.state, "missing");
  assert.equal(overallState(summarizeRequiredChecks(allJobs())), "pending");
});

test("a 'CodeQL' check from another app is ignored, and the codeql job is not mistaken for it", () => {
  const fake = { ...codeScanningRun("completed", "success"), app: { slug: "github-actions" } };
  assert.equal(summarizeCodeScanning([fake, ...allJobs()]).state, "missing");
});

test("summarizeRequiredChecks: the six jobs plus the code scanning check", () => {
  const checks = summarizeRequiredChecks([...allJobs(), codeScanningRun("completed", "neutral")]);
  assert.deepEqual(checks.map((c) => c.name), ["ci", "frontend", "codeql", "gitleaks", "test-guard", "migration-guard", "CodeQL"]);
  assert.equal(checks[6].codeScanning, true);
  assert.equal(overallState(checks), "success");
});

test("green only when the code scanning check has completed too, with exactly the green text", () => {
  const pending = summarizeRequiredChecks([...allJobs(), codeScanningRun("in_progress", null)]);
  assert.ok(!renderComment({ pr: { number: 1 }, checks: pending }).includes(GREEN_TEXT));
  const done = summarizeRequiredChecks([...allJobs(), codeScanningRun("completed", "neutral")]);
  assert.equal(renderComment({ pr: { number: 1 }, checks: done }), `${MARKER}\n${GREEN_TEXT}\n`);
});

test("shouldWaitForCodeScanning: only when the codeql job is done but code scanning is not", () => {
  const wait = (runs) => shouldWaitForCodeScanning(summarizeRequiredChecks(runs));
  assert.equal(wait(allJobs()), true, "codeql done, CodeQL missing");
  assert.equal(wait([...allJobs(), codeScanningRun("in_progress", null)]), true, "CodeQL still running");
  assert.equal(wait([...allJobs({ codeql: ["failure", "completed"] })]), true, "codeql job failed but uploaded");
  assert.equal(wait([...allJobs(), codeScanningRun("completed", "neutral")]), false, "both done");
  assert.equal(wait(allJobs({ codeql: [null, "in_progress"] })), false, "codeql job still running");
});

test("a failed code scanning check is explained with its title and a link", () => {
  const check = summarizeCodeScanning([codeScanningRun("completed", "failure", "2 new alerts including 1 high severity security vulnerability")]);
  const f = codeScanningFinding(check);
  assert.equal(f.kind, "code-scanning");
  assert.equal(f.check, "CodeQL");
  assert.match(f.explanation, /2 new alerts including 1 high severity security vulnerability/);
  assert.match(f.fix, /Security → Code scanning/);
  assert.match(f.fix, /avfärda/i);
  assert.match(f.prompt, /code scanning/i);
});
