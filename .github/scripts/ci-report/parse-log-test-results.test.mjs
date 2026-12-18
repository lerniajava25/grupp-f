// The ci log also holds the results of our own script tests (node --test). A test's name may quote
// any message the parser looks for, so result lines are never findings (seen on PR #70).
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parseJobLog } from "./parse-log.mjs";

const fixture = (name) => readFileSync(new URL(`./fixtures/${name}`, import.meta.url), "utf8");
const STAMP = "2026-12-18T09:14:21.3069074Z ";
const stamped = (lines) => lines.map((l) => STAMP + l).join("\n");
/** What was found; "unknown" is the fallback when nothing was. */
const kinds = (check, log) =>
  parseJobLog(check, log)
    .map((f) => f.kind)
    .filter((k) => k !== "unknown");

// Every message a rule searches for anywhere in a line, as a test could be named.
const NAMES = [
  "compose-check: invalid key shows the key path and how to validate locally",
  "compose-check: YAML syntax error with line number",
  "repo-hygiene: missing frontend/package.json",
  "frontend-check: missing frontend/package.json",
  "repo-hygiene: tracked IDE file: .idea/misc.xml",
  "repo-hygiene: package.json outside frontend/: web/package.json",
  "repo-hygiene: H2 dependency in backend/pom.xml:12",
  "repo-hygiene: forbidden ddl-auto value 'update' in backend/src/main/resources/application.properties:3",
  'frontend-check: missing npm script "lint" in frontend/package.json',
  "docker-smoke: FAILED: docker compose --profile app up failed (build or start)",
  "Rule violated for bundle kommunfix-backend: lines covered ratio is 0.10, but expected minimum is 0.80",
  "Rule 0: org.apache.maven.enforcer.rules.version.RequireJavaVersion failed with message:",
];

const RESULT_LINES = {
  "✔ with duration": (name) => `✔ ${name} (3.801007ms)`,
  "✔ without duration": (name) => `✔ ${name}`,
  "✖ with duration": (name) => `✖ ${name} (3.8ms)`,
  "✖ without duration": (name) => `✖ ${name}`,
  "✔ nested in a suite": (name) => `  ✔ ${name} (0.128861ms)`,
  "skipped": (name) => `﹣ ${name} (0.094269ms) # SKIP`,
  "suite heading": (name) => `▶ ${name}`,
  "ok": (name) => `ok 1 - ${name}`,
  "ok with duration": (name) => `ok 1 - ${name} (3.8ms)`,
  "not ok": (name) => `not ok 2 - ${name}`,
  "not ok with duration": (name) => `not ok 2 - ${name} (3.8ms)`,
  "ok without number": (name) => `ok - ${name}`,
  "ok nested in a suite": (name) => `    ok 1 - ${name}`,
  "TAP subtest heading": (name) => `# Subtest: ${name}`,
  "Vitest ✓": (name) => `   ✓ ${name} 3ms`,
  "Vitest ×": (name) => `   × ${name} 3ms`,
};

for (const [form, line] of Object.entries(RESULT_LINES)) {
  test(`a test result line is no finding: ${form}`, () => {
    for (const name of NAMES) {
      for (const check of ["ci", "frontend"]) {
        assert.deepEqual(kinds(check, line(name)), [], `${check}: ${line(name)}`);
        assert.deepEqual(kinds(check, stamped([line(name)])), [], `${check}, timestamp: ${line(name)}`);
      }
    }
  });
}

test("a coloured test result line is no finding", () => {
  const line = "\u001b[32m✔ compose-check: YAML syntax error with line number \u001b[90m(0.4ms)\u001b[39m\u001b[39m";
  assert.deepEqual(kinds("ci", stamped([line])), []);
});

test("PR #70: one failing JUnit test is the only finding beside the script tests' results", () => {
  const results = stamped(NAMES.map((name) => `✔ ${name} (3.8ms)`));
  const expected = kinds("ci", fixture("test-failure.txt"));
  assert.ok(expected.includes("test-failure"));
  assert.deepEqual(kinds("ci", `${results}\n${fixture("test-failure.txt")}`), expected);
});

test("the scripts' own output still gives findings, also beside the script tests' results", () => {
  const results = stamped(NAMES.map((name) => `✔ ${name} (3.8ms)`));
  const real = {
    compose: "compose-check: yaml: while scanning a simple key at L3.C1",
    "missing-frontend-package-json": "repo-hygiene: missing frontend/package.json",
    "h2-dependency": "##[error]repo-hygiene: H2 dependency in backend/pom.xml:12",
  };
  for (const [kind, line] of Object.entries(real)) {
    assert.deepEqual(kinds("ci", line), [kind], line);
    assert.deepEqual(kinds("ci", `${results}\n${stamped([line])}`), [kind], line);
  }
});

test("a failing script test is still shown in the log excerpt of the unknown finding", () => {
  const [finding, ...rest] = parseJobLog("ci", stamped(["✖ compose-check: fails (1.5ms)"]));
  assert.equal(rest.length, 0);
  assert.equal(finding.kind, "unknown");
  assert.ok(finding.details.some((d) => d.includes("✖ compose-check: fails")));
});
