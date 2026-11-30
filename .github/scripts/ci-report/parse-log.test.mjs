import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { cleanLog, parseJobLog } from "./parse-log.mjs";

const fixture = (name) =>
  readFileSync(new URL(`./fixtures/${name}`, import.meta.url), "utf8");

function only(findings, kind) {
  const matching = findings.filter((f) => f.kind === kind);
  assert.ok(matching.length > 0, `expected a "${kind}" finding, got: ${JSON.stringify(findings.map((f) => f.kind))}`);
  return matching;
}

function assertWellFormed(finding) {
  for (const key of ["check", "kind", "title", "explanation", "fix", "prompt"]) {
    assert.equal(typeof finding[key], "string", `${key} must be a string`);
    assert.ok(finding[key].length > 0, `${key} must not be empty`);
  }
}

test("cleanLog strips BOM, timestamps, ANSI codes and echoed script lines", () => {
  const lines = cleanLog(fixture("test-guard.txt"));
  assert.ok(!lines.some((l) => /^\d{4}-\d\d-\d\dT/.test(l)), "timestamps removed");
  assert.ok(!lines.some((l) => l.includes("\u001b")), "ANSI removed");
  assert.ok(!lines.some((l) => l.includes("\ufeff")), "BOM removed");
  assert.ok(!lines.some((l) => l.startsWith('echo "')), "echoed script source removed");
  assert.ok(lines.includes("Existing test files modified, deleted or moved in this PR:"));
});

test("Spotless: lists unformatted files and says to run spotless:apply", () => {
  const [f] = only(parseJobLog("ci", fixture("spotless.txt")), "spotless");
  assertWellFormed(f);
  assert.equal(f.check, "ci");
  assert.equal(f.file, "backend/src/main/java/se/kommunfix/Ugly.java");
  assert.match(f.fix, /\.\/mvnw spotless:apply/);
  assert.match(f.explanation, /format/i);
});

test("JaCoCo: reports actual vs required coverage and never suggests lowering it", () => {
  const [f] = only(parseJobLog("ci", fixture("jacoco.txt")), "jacoco");
  assertWellFormed(f);
  assert.match(f.explanation, /16 %/);
  assert.match(f.explanation, /80 %/);
  assert.match(f.fix, /test/i);
  assert.match(f.fix, /sänk aldrig/i);
});

test("SpotBugs: maps the bug to a source file, line and bug pattern", () => {
  const [f] = only(parseJobLog("ci", fixture("spotbugs.txt")), "spotbugs");
  assertWellFormed(f);
  assert.equal(f.file, "backend/src/main/java/se/kommunfix/TmpBug.java");
  assert.equal(f.line, 5);
  assert.match(f.title, /ES_COMPARING_PARAMETER_STRING_WITH_EQ/);
  assert.match(f.fix, /spotbugs-exclude\.xml/);
});

test("ArchUnit: explains the controller -> repository violation", () => {
  const findings = only(parseJobLog("ci", fixture("archunit.txt")), "archunit");
  const layering = findings.find((f) => /repositor/i.test(f.title));
  assert.ok(layering, "layering finding");
  assertWellFormed(layering);
  assert.equal(layering.file, "backend/src/main/java/se/kommunfix/report/ReportController.java");
  assert.equal(layering.line, 9);
  assert.match(layering.fix, /service/i);
});

test("ArchUnit: explains the package cycle and names both packages", () => {
  const findings = only(parseJobLog("ci", fixture("archunit.txt")), "archunit");
  const cycle = findings.find((f) => /cykel/i.test(f.title));
  assert.ok(cycle, "cycle finding");
  assertWellFormed(cycle);
  assert.match(cycle.explanation, /geo/);
  assert.match(cycle.explanation, /report/);
  assert.equal(cycle.file, "backend/src/main/java/se/kommunfix/geo/GeoService.java");
  assert.equal(cycle.line, 11);
});

test("ArchUnit: does not also report the same failure as a generic test failure", () => {
  const findings = parseJobLog("ci", fixture("archunit.txt"));
  assert.equal(findings.filter((f) => f.kind === "test-failure").length, 0);
});

test("Failing JUnit test: points at the test and says to change production code", () => {
  const [f] = only(parseJobLog("ci", fixture("test-failure.txt")), "test-failure");
  assertWellFormed(f);
  assert.equal(f.file, "backend/src/test/java/se/kommunfix/health/HealthEndpointTest.java");
  assert.equal(f.line, 26);
  assert.match(f.fix, /produktionskoden/i);
  assert.ok(f.details.join("\n").includes("got: okk"));
});

test("Compile error (real GitHub log): file, line and compiler message", () => {
  const findings = only(parseJobLog("ci", fixture("compile-error.txt")), "compile");
  assert.equal(findings.length, 2, "duplicates from the Maven summary are removed");
  const [f] = findings;
  assertWellFormed(f);
  assert.equal(f.file, "backend/src/test/java/se/kommunfix/health/HealthEndpointTest.java");
  assert.equal(f.line, 9);
  assert.match(f.explanation, /kompilera/i);
});

test("Repo hygiene: tracked .idea is explained with the exact fix", () => {
  const [f] = only(parseJobLog("ci", fixture("repo-hygiene.txt")), "tracked-idea");
  assertWellFormed(f);
  assert.equal(f.file, ".idea/misc.xml");
  assert.match(f.fix, /git rm -r --cached \.idea/);
});

test("Repo hygiene: package.json outside frontend/ and missing frontend/package.json", () => {
  const findings = parseJobLog("ci", fixture("repo-hygiene.txt"));
  const [stray] = only(findings, "package-json-outside-frontend");
  assertWellFormed(stray);
  assert.equal(stray.file, "kommunfix-frontend/package.json");
  assert.match(stray.fix, /git mv/);
  const [missing] = only(findings, "missing-frontend-package-json");
  assertWellFormed(missing);
  assert.equal(missing.file, "frontend/package.json");
});

test("ESLint: one finding per problem with file, line and rule", () => {
  const findings = only(parseJobLog("frontend", fixture("eslint.txt")), "eslint");
  assert.equal(findings.length, 2);
  for (const f of findings) {
    assertWellFormed(f);
    assert.equal(f.check, "frontend");
    assert.equal(f.file, "frontend/src/App.tsx");
    assert.match(f.title, /@typescript-eslint\/no-unused-vars/);
  }
  assert.deepEqual(findings.map((f) => f.line), [2, 3]);
});

test("tsc: TypeScript errors with file, line and a Swedish explanation per error code", () => {
  const findings = only(parseJobLog("frontend", fixture("tsc.txt")), "tsc");
  assert.equal(findings.length, 3);
  for (const f of findings) assertWellFormed(f);
  assert.equal(findings[0].file, "frontend/src/App.tsx");
  assert.equal(findings[0].line, 2);
  assert.match(findings[0].title, /TS6133/);
  assert.match(findings[0].explanation, /används aldrig/i);
  assert.match(findings[1].title, /TS2322/);
  assert.match(findings[1].explanation, /typ/i);
});

test("npm ci: lockfile out of sync", () => {
  const [f] = only(parseJobLog("frontend", fixture("npm-lockfile-out-of-sync.txt")), "npm-lockfile-out-of-sync");
  assertWellFormed(f);
  assert.equal(f.file, "frontend/package-lock.json");
  assert.match(f.fix, /npm install/);
});

test("npm ci: missing lockfile", () => {
  const [f] = only(parseJobLog("frontend", fixture("npm-missing-lockfile.txt")), "npm-missing-lockfile");
  assertWellFormed(f);
  assert.match(f.fix, /package-lock\.json/);
});

test("test-guard: lists changed tests and explains the approval label", () => {
  const [f] = only(parseJobLog("test-guard", fixture("test-guard.txt")), "test-guard");
  assertWellFormed(f);
  assert.deepEqual(f.details, [
    "backend/src/test/java/se/kommunfix/health/HealthEndpointTest.java",
    "frontend/src/App.test.tsx",
  ]);
  assert.match(f.explanation, /tests-change-approved/);
  assert.match(f.fix, /människa/i);
});

test("gitleaks: file, line and rule only; says to rotate; never the secret", () => {
  const findings = only(parseJobLog("gitleaks", fixture("gitleaks.txt")), "gitleaks");
  assert.equal(findings.length, 1);
  const [f] = findings;
  assertWellFormed(f);
  assert.equal(f.file, "backend/application.properties");
  assert.equal(f.line, 2);
  assert.match(f.title, /generic-api-key/);
  assert.match(f.fix, /rotera/i);
  const all = JSON.stringify(findings);
  assert.ok(!all.includes("aws.secret"), "never echoes the Finding line");
  assert.ok(!all.includes("REDACTED"), "never echoes the Secret line");
  assert.ok(!all.includes("test@example.com"), "never echoes author e-mail");
});

test("gitleaks: an unredacted secret in the log is never echoed", () => {
  const raw = [
    "Finding:     password=hunter2-not-real",
    "Secret:      hunter2-not-real",
    "RuleID:      generic-api-key",
    "File:        backend/src/main/resources/application.properties",
    "Line:        7",
    "Commit:      0123456789abcdef0123456789abcdef01234567",
    "##[error]Process completed with exit code 1.",
  ].join("\n");
  const findings = parseJobLog("gitleaks", raw);
  assert.ok(!JSON.stringify(findings).includes("hunter2"));
  assert.equal(findings[0].line, 7);
});

test("gitleaks: unparseable failure shows no raw log lines", () => {
  const raw = "Secret-ish line abc123\n##[error]Process completed with exit code 2.";
  const [f] = parseJobLog("gitleaks", raw);
  assert.equal(f.kind, "unknown");
  assert.deepEqual(f.details, []);
});

test("CodeQL (real GitHub log): rule, file, line and a help link", () => {
  const [f] = only(parseJobLog("codeql", fixture("codeql.txt")), "codeql");
  assertWellFormed(f);
  assert.equal(f.file, "backend/src/test/java/se/kommunfix/health/HealthEndpointTest.java");
  assert.equal(f.line, 25);
  assert.match(f.title, /java\/deprecated-call/);
  assert.match(f.fix, /https:\/\/codeql\.github\.com\/codeql-query-help\/java\/java-deprecated-call\//);
});

test("Unknown error: falls back to the last relevant log lines", () => {
  const [f] = parseJobLog("ci", fixture("unknown.txt"));
  assertWellFormed(f);
  assert.equal(f.kind, "unknown");
  assert.ok(f.details.some((l) => l.includes("shutdown signal")));
  assert.ok(f.details.length <= 20);
  assert.ok(!f.details.some((l) => l.startsWith("Downloading")), "noise filtered");
});

test("Compile error: the missing symbol is shown and given to the agent", () => {
  const findings = only(parseJobLog("ci", fixture("compile-error.txt")), "compile");
  const symbol = findings.find((f) => f.line === 16);
  assert.ok(symbol, "finding for line 16");
  assert.deepEqual(symbol.details, ["symbol: class AutoConfigureMockMvc"]);
  assert.match(symbol.explanation, /AutoConfigureMockMvc/);
  assert.match(symbol.prompt, /AutoConfigureMockMvc/);
});

test("ESLint on GitHub: lines annotated by setup-node's problem matcher (real log)", () => {
  // actions/setup-node registers problem matchers, so the raw log shows "##[error]  6:7  error ...".
  const findings = only(parseJobLog("frontend", fixture("eslint-github-annotated.txt")), "eslint");
  assert.equal(findings.length, 1);
  const [f] = findings;
  assertWellFormed(f);
  assert.equal(f.file, "frontend/src/App.tsx");
  assert.equal(f.line, 6);
  assert.match(f.title, /@typescript-eslint\/no-unused-vars/);
  assert.match(f.explanation, /unusedDemo/);
  assert.equal(parseJobLog("frontend", fixture("eslint-github-annotated.txt")).filter((x) => x.kind === "unknown").length, 0);
});

test("tsc on GitHub: lines annotated by setup-node's problem matcher", () => {
  // Same "##[error]" prefix as the real ESLint log above, applied to the tsc sample.
  const findings = only(parseJobLog("frontend", fixture("tsc-github-annotated.txt")), "tsc");
  assert.equal(findings.length, 3);
  assert.equal(findings[0].file, "frontend/src/App.tsx");
  assert.equal(findings[0].line, 2);
  assert.match(findings[0].title, /TS6133/);
});
