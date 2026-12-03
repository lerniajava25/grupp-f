// Merge blockers from REAL API responses (fixtures/api), captured from this repository:
// - pr21.json: draft PR with a merge conflict and an unresolved review conversation (AGENTS.md:49)
// - pr22.json: draft PR behind main but mergeable (mergeStateStatus BEHIND)
// - pr20.json: merged PR #20, mergeable UNKNOWN, one RESOLVED CodeQL conversation
// - compare-pr21.json / compare-pr22.json: GET /compare/main...<head> (behind_by 2)
// - alert4.json: GET /code-scanning/alerts/4 (java/unused-parameter)
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parseCodeScanningComment, summarizeBlockers } from "./blockers.mjs";

const api = (name) => JSON.parse(readFileSync(new URL(`./fixtures/api/${name}`, import.meta.url), "utf8"));
const pr = (name) => api(name).data.repository.pullRequest;
const clone = (x) => JSON.parse(JSON.stringify(x));
const kinds = (blockers) => blockers.map((b) => b.kind).sort();

function assertWellFormed(b) {
  for (const key of ["kind", "title", "explanation", "fix", "prompt"]) {
    assert.ok(typeof b[key] === "string" && b[key].length > 0, `${b.kind}: ${key} must be a non-empty string`);
  }
}

test("PR with conflict, draft, behind main and an unresolved conversation: every blocker is reported", () => {
  const { blockers, mergeability } = summarizeBlockers({ pullRequest: pr("pr21.json"), compare: api("compare-pr21.json") });
  assert.equal(mergeability, "CONFLICTING");
  assert.deepEqual(kinds(blockers), ["behind", "conflict", "conversation", "draft"]);
  blockers.forEach(assertWellFormed);

  const conversation = blockers.find((b) => b.kind === "conversation");
  assert.equal(conversation.file, "AGENTS.md");
  assert.equal(conversation.line, 49);
  assert.equal(conversation.author, "christofferborg");
  assert.match(conversation.explanation, /Should this row describe Flyway migrations instead\?/);
  assert.match(conversation.fix, /Resolve conversation/);
  assert.match(conversation.prompt, /AGENTS\.md:49/);
  assert.match(conversation.prompt, /@christofferborg/);

  const conflict = blockers.find((b) => b.kind === "conflict");
  assert.match(conflict.fix, /git merge origin\/main/);
  assert.match(conflict.explanation, /körs inte/i, "explains that pull_request checks do not run during a conflict");

  const behind = blockers.find((b) => b.kind === "behind");
  assert.match(behind.explanation, /2 commits/);
  assert.match(behind.fix, /Update branch/);

  assert.match(blockers.find((b) => b.kind === "draft").fix, /Ready for review/);
});

test("PR behind main but mergeable: behind and draft, no conflict", () => {
  const { blockers, mergeability } = summarizeBlockers({ pullRequest: pr("pr22.json"), compare: api("compare-pr22.json") });
  assert.equal(mergeability, "MERGEABLE");
  assert.deepEqual(kinds(blockers), ["behind", "draft"]);
});

test("resolved conversations are not blockers; UNKNOWN mergeability is passed on (never green)", () => {
  const { blockers, mergeability } = summarizeBlockers({ pullRequest: pr("pr20.json"), compare: { behind_by: 0 } });
  assert.deepEqual(blockers, []);
  assert.equal(mergeability, "UNKNOWN");
});

test("parseCodeScanningComment reads the real CodeQL review comment", () => {
  const body = pr("pr20.json").reviewThreads.nodes[0].comments.nodes[0].body;
  assert.deepEqual(parseCodeScanningComment(body), {
    tool: "CodeQL",
    ruleName: "Useless parameter",
    message: "The parameter 'originalFilename' is never used.",
    alertNumber: 4,
  });
  assert.equal(parseCodeScanningComment("just a human comment"), null);
});

test("unresolved CodeQL conversation: rule id, message, file and line (outdated thread uses originalLine)", () => {
  const pull = clone(pr("pr20.json"));
  pull.reviewThreads.nodes[0].isResolved = false; // it WAS unresolved on PR #20 before the fix
  const { blockers } = summarizeBlockers({ pullRequest: pull, compare: { behind_by: 0 }, alerts: { 4: api("alert4.json") } });
  assert.deepEqual(kinds(blockers), ["code-scanning-conversation"]);
  const [b] = blockers;
  assertWellFormed(b);
  assert.equal(b.file, "backend/src/main/java/se/kommunfix/storage/StorageService.java");
  assert.equal(b.line, 37);
  assert.equal(b.author, "github-advanced-security");
  assert.match(b.title, /java\/unused-parameter/);
  assert.match(b.explanation, /Useless parameter/);
  assert.match(b.explanation, /The parameter 'originalFilename' is never used\./);
  const alertLink = b.fix.match(/https:\/\/\S+?\/code-scanning\/\d+/)?.[0];
  assert.equal(alertLink, "https://github.com/lerniajava25/grupp-f/security/code-scanning/4");
  assert.match(
    b.prompt,
    /^CodeQL note \(java\/unused-parameter, Useless parameter\): The parameter 'originalFilename' is never used\. in backend\/src\/main\/java\/se\/kommunfix\/storage\/StorageService\.java:37 – fix it/,
  );
});

test("CodeQL conversation without alert details still names the rule from the comment", () => {
  const pull = clone(pr("pr20.json"));
  pull.reviewThreads.nodes[0].isResolved = false;
  const [b] = summarizeBlockers({ pullRequest: pull, compare: { behind_by: 0 } }).blockers;
  assert.match(b.title, /Useless parameter/);
  assert.match(b.prompt, /^CodeQL note \(Useless parameter\)/);
});

test("not behind when behind_by is 0 or the comparison is unavailable", () => {
  const pull = pr("pr22.json");
  assert.ok(!kinds(summarizeBlockers({ pullRequest: pull, compare: { behind_by: 0 } }).blockers).includes("behind"));
  assert.ok(!kinds(summarizeBlockers({ pullRequest: pull, compare: null }).blockers).includes("behind"));
});
