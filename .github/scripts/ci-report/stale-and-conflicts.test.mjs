// No PR keeps "✅ Allt grönt" after main moved on, and conflicts / "behind main" get the same kind of
// agent prompt as failed checks. Fixtures: real API responses in fixtures/api (see blockers.test.mjs).
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { summarizeBlockers } from "./blockers.mjs";
import { refreshTargets } from "./events.mjs";
import { effectiveMergeability } from "./merge-state.mjs";
import { renderComment, GREEN_TEXT, MARKER, AGENT_RULE } from "./report.mjs";

const api = (name) => JSON.parse(readFileSync(new URL(`./fixtures/api/${name}`, import.meta.url), "utf8"));
const pr = (name) => api(name).data.repository.pullRequest;
const clone = (x) => JSON.parse(JSON.stringify(x));
const green = (name) => ({ name, state: "success" });
const ALL_GREEN = ["ci", "frontend", "codeql", "gitleaks", "test-guard", "migration-guard", "CodeQL"].map(green);
const promptOf = (body) => body.slice(body.lastIndexOf("```text"));

test("a conflict lists the files and tells the agent exactly what to do", () => {
  const pull = clone(pr("pr21.json"));
  pull.isDraft = false;
  pull.reviewThreads = { nodes: [] };
  const { blockers } = summarizeBlockers({
    pullRequest: pull,
    compare: api("compare-pr21.json"),
    conflictFiles: ["docs/api-images.md", "README.md"],
  });
  const conflict = blockers.find((b) => b.kind === "conflict");
  assert.equal(
    conflict.prompt,
    `Merge origin/main into ${pull.headRefName}, resolve the conflicts in docs/api-images.md, README.md keeping both sides' intent, run ./mvnw verify, push.`,
  );
  assert.match(conflict.explanation, /`docs\/api-images\.md`/);
  assert.match(conflict.explanation, /`README\.md`/);
});

test("a conflict without a file list (git unavailable) still gets the merge prompt", () => {
  const { blockers } = summarizeBlockers({ pullRequest: pr("pr21.json"), compare: api("compare-pr21.json") });
  const conflict = blockers.find((b) => b.kind === "conflict");
  assert.match(conflict.prompt, /^Merge origin\/main into test\/blockers-conflict, resolve every conflict keeping both sides' intent, run \.\/mvnw verify, push\.$/);
});

test("behind main: Update branch, or the same merge prompt", () => {
  const pull = pr("pr22.json");
  const { blockers } = summarizeBlockers({ pullRequest: pull, compare: api("compare-pr22.json") });
  const behind = blockers.find((b) => b.kind === "behind");
  assert.match(behind.prompt, /2 commits behind main/);
  assert.match(behind.prompt, /clicks Update branch/);
  assert.match(behind.prompt, /merge origin\/main into test\/blockers-behind/);
  assert.match(behind.prompt, /run \.\/mvnw verify, push\./);
});

test("the conflict and behind prompts appear in the agent prompt like failed checks", () => {
  const pull = clone(pr("pr21.json"));
  pull.isDraft = false;
  pull.reviewThreads = { nodes: [] };
  const { blockers, mergeability } = summarizeBlockers({
    pullRequest: pull,
    compare: api("compare-pr21.json"),
    conflictFiles: ["docs/api-images.md"],
  });
  const body = renderComment({ pr: { number: 21, branch: pull.headRefName, headSha: "a".repeat(40) }, checks: ALL_GREEN, blockers, mergeability });
  const prompt = promptOf(body);
  assert.match(prompt, /\[merge\] Merge origin\/main into test\/blockers-conflict, resolve the conflicts in docs\/api-images\.md/);
  assert.match(prompt, /\[merge\] The branch test\/blockers-conflict is 2 commits behind main/);
  assert.ok(prompt.includes(AGENT_RULE));
});

test("stale green is replaced: the same PR after main moved on is no longer green", () => {
  const before = renderComment({ pr: { number: 22, headSha: "b".repeat(40) }, checks: ALL_GREEN, blockers: [], mergeability: "MERGEABLE" });
  assert.equal(before, `${MARKER}\n${GREEN_TEXT}\n`);

  // main got a new commit: the comparison says behind (and GitHub may still say MERGEABLE)
  const pull = clone(pr("pr22.json"));
  pull.isDraft = false;
  const { blockers, mergeability } = summarizeBlockers({ pullRequest: pull, compare: api("compare-pr22.json") });
  const after = renderComment({ pr: { number: 22, branch: pull.headRefName, headSha: "b".repeat(40) }, checks: ALL_GREEN, blockers, mergeability });
  assert.notEqual(after, before);
  assert.ok(!after.includes(GREEN_TEXT));
  assert.match(after, /Update branch/);
});

test("stale green is replaced even when the comparison with main failed", () => {
  const pull = clone(pr("pr22.json"));
  pull.isDraft = false;
  const { blockers, mergeability } = summarizeBlockers({ pullRequest: pull, compare: null });
  const body = renderComment({
    pr: { number: 22, headSha: "b".repeat(40) },
    checks: ALL_GREEN,
    blockers,
    mergeability: effectiveMergeability(mergeability, null),
  });
  assert.ok(!body.includes(GREEN_TEXT));
});

test("a push to main itself refreshes every open PR right away", () => {
  assert.deepEqual(refreshTargets("push", { ref: "refs/heads/main", repository: { default_branch: "main" } }), { mode: "all" });
  assert.deepEqual(refreshTargets("push", { ref: "refs/heads/feature/x", repository: { default_branch: "main" } }), { mode: "skip" });
  assert.deepEqual(refreshTargets("push", { ref: "refs/tags/v1", repository: { default_branch: "main" } }), { mode: "skip" });
});

test("the ci-report workflow runs on pushes to main (same job name)", () => {
  const workflow = readFileSync(new URL("../../workflows/ci-report.yml", import.meta.url), "utf8");
  const on = workflow.slice(workflow.indexOf("\non:"), workflow.indexOf("\npermissions:"));
  assert.match(on, /\n  push:\n    branches: \[main\]/);
  assert.match(workflow, /\n  ci-report:\n    name: ci-report\n/);
});
