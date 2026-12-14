// Tests for `docker-smoke.sh --frontend`: after the backend answers ok, the frontend image is built
// and started, and Nginx must serve index.html and proxy /api to the backend. Fake `docker` and
// `curl` commands, so no container is started (see docker-smoke.test.mjs for the backend part).
import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const HERE = dirname(fileURLToPath(import.meta.url));
const SCRIPT = join(HERE, "docker-smoke.sh");
const INDEX = '<!doctype html><html><body><div id="root"></div></body></html>';
const OK = '{"status":"ok"}';

/** index / route / api: what the frontend port answers ("" = connection error). */
function smoke(t, { index = INDEX, route = INDEX, api = OK, backend = OK, frontendUpExit = 0 } = {}) {
  const dir = mkdtempSync(join(tmpdir(), "docker-smoke-frontend-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const bin = join(dir, "bin");
  const calls = join(dir, "calls.log");
  mkdirSync(bin);
  writeFileSync(join(dir, ".env"), "POSTGRES_PASSWORD=x\n");
  writeFileSync(calls, "");
  const fake = (name, body) => {
    writeFileSync(join(bin, name), `#!/bin/sh\necho "${name} $*" >> "${calls}"\n${body}\n`);
    chmodSync(join(bin, name), 0o755);
  };
  const answer = (body) => (body ? `printf '%s' '${body}'; exit 0` : "exit 7");
  fake(
    "docker",
    `case "$*" in
  *" up "*frontend) exit ${frontendUpExit} ;;
  *" logs "*frontend) echo "frontend-1  | [emerg] host not found in upstream"; exit 0 ;;
  *) exit 0 ;;
esac`,
  );
  fake(
    "curl",
    `case "$*" in
  *:8080/api/health) ${answer(backend)} ;;
  *:8081/api/health) ${answer(api)} ;;
  *:8081/) ${answer(index)} ;;
  *:8081/*) ${answer(route)} ;;
  *) exit 7 ;;
esac`,
  );
  const r = spawnSync("bash", [SCRIPT, "--frontend"], {
    cwd: dir,
    encoding: "utf8",
    env: { ...process.env, PATH: `${bin}:${process.env.PATH}`, SMOKE_TIMEOUT: "2", SMOKE_INTERVAL: "0.2" },
  });
  return { status: r.status, out: r.stdout + r.stderr, calls: readFileSync(calls, "utf8") };
}

test("passes when Nginx serves index.html and proxies /api/health", (t) => {
  const { status, out, calls } = smoke(t);
  assert.equal(status, 0, out);
  assert.match(out, /docker-smoke: OK: frontend serves index\.html and proxies \/api\/health/);
  assert.match(calls, /curl .*http:\/\/127\.0\.0\.1:8081\/\n/);
  assert.match(calls, /curl .*http:\/\/127\.0\.0\.1:8081\/api\/health/);
  assert.match(calls, /docker compose --profile app down -v/);
});

test("starts the frontend only after the backend answered ok", (t) => {
  const { calls } = smoke(t);
  assert.ok(calls.indexOf(":8080/api/health") < calls.search(/up -d --build frontend/), calls);
  const broken = smoke(t, { backend: "" });
  assert.equal(broken.status, 1);
  assert.match(broken.out, /FAILED: \/api\/health did not answer ok within/);
  assert.doesNotMatch(broken.calls, /up -d --build frontend/);
});

for (const [name, answers, message] of [
  ["index.html is not served", { index: "" }, /FAILED: frontend \/ did not serve index\.html within 2 s/],
  ["/ is Nginx's default page", { index: "<h1>Welcome to nginx!</h1>" }, /FAILED: frontend \/ did not serve index\.html/],
  ["client-side routes are not served", { route: "" }, /FAILED: frontend client-side route did not serve index\.html/],
  ["/api is not proxied", { api: "" }, /FAILED: frontend \/api\/health did not answer ok through Nginx within 2 s/],
  ["/api falls back to index.html", { api: INDEX }, /FAILED: frontend \/api\/health did not answer ok through Nginx/],
]) {
  test(`fails when ${name}`, (t) => {
    const { status, out, calls } = smoke(t, answers);
    assert.equal(status, 1, out);
    assert.match(out, message);
    assert.match(out, /::error file=frontend\/Dockerfile::/);
    assert.match(out, /docker-smoke: frontend log: frontend-1 {2}\| \[emerg\] host not found/);
    assert.match(calls, /docker compose --profile app down -v/);
  });
}

test("fails when the frontend image cannot be built or started", (t) => {
  const { status, out } = smoke(t, { frontendUpExit: 1 });
  assert.equal(status, 1);
  assert.match(out, /FAILED: frontend: docker compose --profile app up failed \(build or start\)/);
});

test("an unknown option is an error, never a silently skipped check", () => {
  const r = spawnSync("bash", [SCRIPT, "--fronted"], { encoding: "utf8", env: { ...process.env, PATH: "/usr/bin:/bin" } });
  assert.equal(r.status, 2);
});

test("the ci job runs the smoke test with the frontend", () => {
  const ci = readFileSync(join(HERE, "../workflows/ci.yml"), "utf8");
  assert.match(ci, /run: bash \.github\/scripts\/docker-smoke\.sh --frontend\n/);
});
