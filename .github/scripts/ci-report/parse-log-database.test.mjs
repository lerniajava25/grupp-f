// Failure messages for the database rules: migration-guard and repo-hygiene's H2/ddl-auto checks.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parseJobLog } from "./parse-log.mjs";
import { REQUIRED_CHECKS } from "./checks.mjs";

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

const M = "backend/src/main/resources/db/migration";

test("migration-guard is a required check", () => {
  assert.ok(REQUIRED_CHECKS.includes("migration-guard"));
});

test("migration-guard: lists every changed migration and says to add a new one; no override label", () => {
  const findings = parseJobLog("migration-guard", fixture("migration-guard.txt"));
  assert.equal(findings.filter((f) => f.kind === "unknown").length, 0);
  const [f] = only(findings, "migration-guard");
  assertWellFormed(f);
  assert.equal(f.check, "migration-guard");
  assert.equal(f.file, `${M}/V1__create_cases.sql`);
  assert.deepEqual(f.details, [
    `${M}/V1__create_cases.sql (modified)`,
    `${M}/V2__add_title.sql (renamed to ${M}/V2__add_case_title.sql)`,
    `${M}/V3__municipality_geom.sql (deleted)`,
  ]);
  assert.match(f.explanation, /Flyway/);
  assert.match(f.fix, /git checkout origin\/main --/);
  assert.match(f.fix, /ny migration/i);
  assert.match(f.prompt, /new migration/i);
  assert.match(f.prompt, new RegExp(`${M}/V1__create_cases\\.sql`));
  // There is no approval label for migrations: the message must not suggest one.
  assert.doesNotMatch(f.explanation + f.fix + f.prompt, /label|etikett|approved/i);
});

test("repo-hygiene: H2 dependency with file and line, says to use Testcontainers + postgis", () => {
  const findings = parseJobLog("ci", fixture("repo-hygiene-database.txt"));
  assert.equal(findings.filter((f) => f.kind === "unknown").length, 0);
  const [f] = only(findings, "h2-dependency");
  assertWellFormed(f);
  assert.equal(f.file, "backend/pom.xml");
  assert.equal(f.line, 58);
  assert.match(f.fix, /Testcontainers/);
  assert.match(f.fix, /postgis\/postgis/);
  assert.match(f.prompt, /H2/);
});

test("repo-hygiene: forbidden ddl-auto values, one finding per occurrence, says to use Flyway", () => {
  const findings = only(parseJobLog("ci", fixture("repo-hygiene-database.txt")), "ddl-auto");
  assert.equal(findings.length, 2);
  for (const f of findings) {
    assertWellFormed(f);
    assert.match(f.fix, /validate/);
    assert.match(f.fix, /db\/migration/);
  }
  assert.deepEqual(
    findings.map((f) => [f.file, f.line]),
    [
      ["backend/src/main/resources/application.properties", 7],
      ["backend/src/test/java/se/kommunfix/cases/CaseRepositoryTest.java", 14],
    ],
  );
  assert.match(findings[0].explanation, /update/);
  assert.match(findings[1].explanation, /create-drop/);
});
