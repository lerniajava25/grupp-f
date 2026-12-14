// The frontend part of the Docker smoke test must point at the frontend, not at the backend image.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parseJobLog } from "./parse-log.mjs";

const fixture = (name) => readFileSync(new URL(`./fixtures/${name}`, import.meta.url), "utf8");

function smokeFinding(log) {
  const findings = parseJobLog("ci", log);
  assert.equal(findings.filter((f) => f.kind === "unknown").length, 0);
  const smoke = findings.filter((f) => f.kind === "docker-smoke");
  assert.equal(smoke.length, 1);
  return smoke[0];
}

test("docker-smoke: /api not proxied by Nginx", () => {
  const f = smokeFinding(fixture("docker-smoke-frontend-proxy.txt"));
  assert.equal(f.file, "frontend/Dockerfile");
  assert.match(f.title, /frontend/);
  assert.match(f.explanation, /Nginx/);
  assert.match(f.explanation, /180 s/);
  assert.ok(f.details.some((d) => d.includes("host not found in upstream")), JSON.stringify(f.details));
  assert.match(f.fix, /docker compose logs frontend/);
  assert.match(f.prompt, /frontend\/nginx\.conf/);
  assert.match(f.prompt, /do not skip or weaken/);
});

test("docker-smoke: the frontend image does not build", () => {
  const f = smokeFinding(
    "2026-12-14T10:00:00.0000000Z ##[error]docker-smoke: FAILED: frontend: docker compose --profile app up failed (build or start)\n",
  );
  assert.equal(f.file, "frontend/Dockerfile");
  assert.match(f.explanation, /bygga/);
});
