// Tests for docker-smoke.sh: builds and starts the backend with docker compose --profile app and
// fails unless /api/health answers ok in time. Fake `docker` and `curl` commands stand in for the
// real ones, so this test never starts a container.
import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtempSync, writeFileSync, readFileSync, rmSync, chmodSync, existsSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const SCRIPT = join(dirname(fileURLToPath(import.meta.url)), "docker-smoke.sh");

/**
 * Runs the script in a throwaway folder (with a .env) and fake commands.
 * upExit: exit code of `docker compose ... up`; health: what `curl` prints ("" = connection error).
 */
function smoke(t, { upExit = 0, health = '{"status":"ok"}', timeout = "2" } = {}) {
  const dir = mkdtempSync(join(tmpdir(), "docker-smoke-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const bin = join(dir, "bin");
  const calls = join(dir, "calls.log");
  writeFileSync(join(dir, ".env"), "POSTGRES_PASSWORD=x\n");
  spawnSync("mkdir", [bin]);
  const fake = (name, body) => {
    writeFileSync(
      join(bin, name),
      `#!/bin/sh\necho "${name} $* [project=$COMPOSE_PROJECT_NAME]" >> "${calls}"\n${body}\n`,
    );
    chmodSync(join(bin, name), 0o755);
  };
  fake(
    "docker",
    `case "$*" in
  *" up "*) exit ${upExit} ;;
  *" logs "*) echo "backend-1  | APPLICATION FAILED TO START"; exit 0 ;;
  *) exit 0 ;;
esac`,
  );
  fake("curl", health ? `printf '%s' '${health}'; exit 0` : "exit 7");
  const r = spawnSync("bash", [SCRIPT], {
    cwd: dir,
    encoding: "utf8",
    env: { ...process.env, PATH: `${bin}:${process.env.PATH}`, SMOKE_TIMEOUT: timeout, SMOKE_INTERVAL: "0.2" },
  });
  return {
    status: r.status,
    out: r.stdout + r.stderr,
    calls: existsSync(calls) ? readFileSync(calls, "utf8") : "",
  };
}

test("passes when /api/health answers ok, and always tears down", (t) => {
  const { status, out, calls } = smoke(t);
  assert.equal(status, 0, out);
  assert.match(out, /docker-smoke: OK: \/api\/health answered ok after \d+ s/);
  assert.match(calls, /docker compose --profile app up -d --build/);
  assert.match(calls, /curl .*http:\/\/127\.0\.0\.1:8080\/api\/health/);
  assert.match(calls, /docker compose --profile app down -v/);
  assert.doesNotMatch(calls, /docker (image )?push/, "never pushes an image");
});

test("fails with a stable message and the backend log when health never answers ok", (t) => {
  const { status, out, calls } = smoke(t, { health: "" });
  assert.equal(status, 1);
  assert.match(out, /docker-smoke: FAILED: \/api\/health did not answer ok within 2 s/);
  assert.match(out, /docker-smoke: backend log: backend-1 {2}\| APPLICATION FAILED TO START/);
  assert.match(calls, /docker compose --profile app down -v/);
});

test("an answer that is not ok does not count", (t) => {
  const { status, out } = smoke(t, { health: '{"status":"down"}' });
  assert.equal(status, 1);
  assert.match(out, /did not answer ok within/);
});

test("fails when the image cannot be built or the services cannot start", (t) => {
  const { status, out, calls } = smoke(t, { upExit: 1 });
  assert.equal(status, 1);
  assert.match(out, /docker-smoke: FAILED: docker compose --profile app up failed \(build or start\)/);
  assert.doesNotMatch(calls, /curl/);
  assert.match(calls, /docker compose --profile app down -v/);
});

test("uses its own compose project, so it never removes a developer's local data", (t) => {
  const { calls } = smoke(t);
  for (const line of calls.split("\n").filter((l) => l.startsWith("docker compose"))) {
    assert.match(line, /\[project=kommunfix-smoke\]/, line);
  }
});
