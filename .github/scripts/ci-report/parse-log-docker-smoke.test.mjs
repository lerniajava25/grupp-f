// The ci job's Docker smoke test (docker-smoke.sh): the backend image must build, start with
// docker compose --profile app and answer ok on /api/health.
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

test("docker-smoke: health timeout explains it in Swedish with the backend's error lines", () => {
  const findings = parseJobLog("ci", fixture("docker-smoke-health.txt"));
  assert.equal(findings.filter((f) => f.kind === "unknown").length, 0);
  const [f] = only(findings, "docker-smoke");
  assertWellFormed(f);
  assert.equal(f.check, "ci");
  assert.equal(f.file, "backend/Dockerfile");
  assert.match(f.title, /Docker/);
  assert.match(f.explanation, /\/api\/health/);
  assert.match(f.explanation, /180 s/);
  assert.ok(f.details.some((d) => d.includes("APPLICATION FAILED TO START")), JSON.stringify(f.details));
  assert.ok(f.details.some((d) => d.includes("Flyway failed to connect")));
  assert.ok(!f.details.some((d) => d.includes("docker-smoke:")), "the prefix is stripped");
  assert.match(f.fix, /docker compose --profile app up --build/);
  assert.match(f.prompt, /docker-smoke/);
  assert.match(f.prompt, /\/api\/health/);
});

test("docker-smoke: a failed build or start points at the Dockerfile and compose", () => {
  const [f] = only(parseJobLog("ci", fixture("docker-smoke-build.txt")), "docker-smoke");
  assertWellFormed(f);
  assert.equal(f.file, "backend/Dockerfile");
  assert.match(f.explanation, /bygg|start/i);
  assert.match(f.prompt, /build or start/);
});

test("docker-smoke: an OK line is no finding", () => {
  const findings = parseJobLog(
    "ci",
    "2026-12-10T15:05:00.0000001Z docker-smoke: OK: /api/health answered ok after 42 s\n",
  );
  assert.equal(findings.filter((f) => f.kind === "docker-smoke").length, 0);
});
