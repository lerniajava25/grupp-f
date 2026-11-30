// The codeql job's gate, tested with real SARIF from this repo:
// - main-full-analysis.sarif: full analysis of main (2 open security alerts, #2 and #3)
// - pr14-diff-restricted.sarif: PR #14's analysis; CodeQL restricted it to the PR diff
//   (extension codeql-action/pr-diff-range), so it had 0 results and the old gate passed.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync, mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { evaluateSarif } from "./gate.mjs";

const fixturePath = (name) => fileURLToPath(new URL(`./fixtures/${name}`, import.meta.url));
const load = (name) => JSON.parse(readFileSync(fixturePath(name), "utf8"));
const clone = (x) => JSON.parse(JSON.stringify(x));
const GATE = fileURLToPath(new URL("./gate.mjs", import.meta.url));

test("full analysis of main: both open security alerts fail the gate", () => {
  const result = evaluateSarif([load("main-full-analysis.sarif")]);
  assert.equal(result.diffRestricted, false);
  assert.equal(result.failed, true);
  assert.deepEqual(
    result.problems.map((p) => [p.ruleId, p.uri, p.line, p.security]),
    [
      ["js/xss-through-dom", "frontend/src/App.tsx", 118, true],
      ["js/file-access-to-http", ".github/scripts/ci-report/main.mjs", 27, true],
    ],
  );
});

test("PR #14's diff-restricted SARIF fails the gate (this is why the old gate passed)", () => {
  const result = evaluateSarif([load("pr14-diff-restricted.sarif")]);
  assert.equal(result.problems.length, 0, "the restricted SARIF hides the existing alerts");
  assert.equal(result.diffRestricted, true);
  assert.equal(result.failed, true);
});

test("a security alert fails even at level note", () => {
  const sarif = clone(load("main-full-analysis.sarif"));
  sarif.runs[0].results = [{ ...sarif.runs[0].results[0], level: "note" }];
  const result = evaluateSarif([sarif]);
  assert.equal(result.failed, true);
  assert.equal(result.problems[0].security, true);
});

test("a non-security note (code quality recommendation) does not fail", () => {
  const sarif = clone(load("main-full-analysis.sarif"));
  const base = sarif.runs[0].results[0];
  sarif.runs[0].results = [{ ...base, ruleId: "js/unused-local-variable", rule: { id: "js/unused-local-variable" }, level: "note" }];
  const result = evaluateSarif([sarif]);
  assert.equal(result.failed, false);
  assert.equal(result.problems.length, 0);
});

test("a full analysis without results passes", () => {
  const sarif = clone(load("main-full-analysis.sarif"));
  sarif.runs[0].results = [];
  assert.equal(evaluateSarif([sarif]).failed, false);
});

test("every SARIF file counts: one clean file does not hide another file's alert", () => {
  const clean = clone(load("main-full-analysis.sarif"));
  clean.runs[0].results = [];
  const result = evaluateSarif([clean, load("main-full-analysis.sarif")]);
  assert.equal(result.failed, true);
  assert.equal(result.problems.length, 2);
});

test("CLI: exit 1 with one line per alert; exit 0 when clean", () => {
  const failing = spawnSync(process.execPath, [GATE, fixturePath("main-full-analysis.sarif")], { encoding: "utf8" });
  assert.equal(failing.status, 1);
  assert.match(failing.stdout, /^warning: js\/xss-through-dom frontend\/src\/App\.tsx:118 /m);
  assert.match(failing.stdout, /^warning: js\/file-access-to-http \.github\/scripts\/ci-report\/main\.mjs:27 /m);
  assert.match(failing.stdout, /CodeQL findings \(error\/warning\/security\): 2/);

  const restricted = spawnSync(process.execPath, [GATE, fixturePath("pr14-diff-restricted.sarif")], { encoding: "utf8" });
  assert.equal(restricted.status, 1);
  assert.match(restricted.stdout, /restricted to the pull request diff/);

  const dir = mkdtempSync(join(tmpdir(), "codeql-gate-"));
  const cleanFile = join(dir, "clean.sarif");
  const clean = clone(load("main-full-analysis.sarif"));
  clean.runs[0].results = [];
  writeFileSync(cleanFile, JSON.stringify(clean));
  const passing = spawnSync(process.execPath, [GATE, cleanFile], { encoding: "utf8" });
  assert.equal(passing.status, 0, passing.stdout + passing.stderr);
});

test("CLI: no SARIF files is an error, not a pass", () => {
  const none = spawnSync(process.execPath, [GATE], { encoding: "utf8" });
  assert.equal(none.status, 1);
});
