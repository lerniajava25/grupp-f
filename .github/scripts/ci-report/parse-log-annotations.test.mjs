// Tests for logs as GitHub stores them when problem matchers annotate lines with "##[error]".
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parseJobLog } from "./parse-log.mjs";

const fixture = (name) =>
  readFileSync(new URL(`./fixtures/${name}`, import.meta.url), "utf8");

function only(findings, kind) {
  const matching = findings.filter((f) => f.kind === kind);
  assert.ok(matching.length > 0, `expected a "${kind}" finding, got: ${JSON.stringify(findings.map((f) => f.kind))}`);
  return matching;
}

test("ESLint on GitHub: lines annotated by setup-node's problem matcher (real log)", () => {
  // actions/setup-node registers problem matchers, so the raw log shows "##[error]  6:7  error ...".
  const findings = parseJobLog("frontend", fixture("eslint-github-annotated.txt"));
  assert.equal(findings.filter((x) => x.kind === "unknown").length, 0);
  const eslint = only(findings, "eslint");
  assert.equal(eslint.length, 1);
  const [f] = eslint;
  for (const key of ["check", "kind", "title", "explanation", "fix", "prompt"]) {
    assert.ok(typeof f[key] === "string" && f[key].length > 0, `${key} must be a non-empty string`);
  }
  assert.equal(f.file, "frontend/src/App.tsx");
  assert.equal(f.line, 6);
  assert.match(f.title, /@typescript-eslint\/no-unused-vars/);
  assert.match(f.explanation, /unusedDemo/);
});

test("tsc on GitHub: lines annotated by setup-node's problem matcher", () => {
  // Same "##[error]" prefix as the real ESLint log above, applied to the tsc sample.
  const findings = only(parseJobLog("frontend", fixture("tsc-github-annotated.txt")), "tsc");
  assert.equal(findings.length, 3);
  assert.equal(findings[0].file, "frontend/src/App.tsx");
  assert.equal(findings[0].line, 2);
  assert.match(findings[0].title, /TS6133/);
});
