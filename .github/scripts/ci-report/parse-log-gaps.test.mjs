// Failure messages added with the stricter frontend job, Vitest and docker compose validation.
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

function assertWellFormed(finding) {
  for (const key of ["check", "kind", "title", "explanation", "fix", "prompt"]) {
    assert.ok(typeof finding[key] === "string" && finding[key].length > 0, `${key} must be a non-empty string`);
  }
}

test("frontend-check: one finding per missing npm script", () => {
  const findings = parseJobLog("frontend", fixture("frontend-check-scripts.txt"));
  assert.equal(findings.filter((f) => f.kind === "unknown").length, 0);
  const missing = only(findings, "frontend-script-missing");
  assert.equal(missing.length, 2);
  for (const f of missing) {
    assertWellFormed(f);
    assert.equal(f.file, "frontend/package.json");
  }
  assert.match(missing[0].title, /"test"/);
  assert.match(missing[0].fix, /"test": "vitest run"/);
  assert.match(missing[1].title, /"build"/);
  assert.match(missing[1].explanation, /lint, test och build/);
});

test("frontend-check: missing frontend/package.json", () => {
  const [f] = only(parseJobLog("frontend", fixture("frontend-check-no-package-json.txt")), "missing-frontend-package-json");
  assertWellFormed(f);
  assert.equal(f.file, "frontend/package.json");
});

test("compose-check: invalid key shows the key path and how to validate locally", () => {
  const findings = parseJobLog("ci", fixture("compose-invalid-key.txt"));
  assert.equal(findings.filter((f) => f.kind === "unknown").length, 0);
  const [f] = only(findings, "compose");
  assertWellFormed(f);
  assert.equal(f.file, "docker-compose.yml");
  assert.match(f.explanation, /services\.db\.imagee/);
  assert.ok(!f.explanation.includes("/home/runner"), "runner paths are stripped");
  assert.match(f.fix, /docker compose config -q/);
});

test("compose-check: YAML syntax error with line number", () => {
  const [f] = only(parseJobLog("ci", fixture("compose-yaml-error.txt")), "compose");
  assertWellFormed(f);
  assert.equal(f.file, "docker-compose.yml");
  assert.equal(f.line, 24);
  assert.match(f.explanation, /YAML/);
});

test("Vitest: failing test with name, file, line and message, without the DOM dump", () => {
  const findings = parseJobLog("frontend", fixture("vitest.txt"));
  assert.equal(findings.filter((f) => f.kind === "unknown").length, 0);
  const vitest = only(findings, "vitest");
  assert.equal(vitest.length, 1);
  const [f] = vitest;
  assertWellFormed(f);
  assert.equal(f.check, "frontend");
  assert.equal(f.file, "frontend/src/App.test.tsx");
  assert.equal(f.line, 9);
  assert.match(f.title, /App > renders the KommunFix header/);
  assert.match(f.explanation, /Unable to find an element with the text: KommunFix/);
  assert.match(f.fix, /produktionskoden/);
  assert.ok(f.details.length <= 15);
  assert.ok(!f.details.some((d) => d.includes("<body>") || d.includes("class=")), "no DOM dump");
  assert.match(f.prompt, /fix the production code, not the test/);
});

test("npm run with a missing script is explained on its own", () => {
  const findings = parseJobLog("frontend", fixture("npm-missing-script.txt"));
  const [f] = only(findings, "frontend-script-missing");
  assert.equal(findings.length, 1);
  assert.match(f.title, /"test"/);
});

test("npm run with a missing script maps to the same finding as frontend-check (no duplicate)", () => {
  const raw = fixture("frontend-check-scripts.txt") + fixture("npm-missing-script.txt");
  const findings = parseJobLog("frontend", raw);
  assert.equal(findings.filter((f) => f.kind === "unknown").length, 0);
  const missing = only(findings, "frontend-script-missing");
  assert.deepEqual(
    missing.map((f) => f.title),
    ['npm-skriptet "test" saknas i frontend/package.json', 'npm-skriptet "build" saknas i frontend/package.json'],
  );
});
