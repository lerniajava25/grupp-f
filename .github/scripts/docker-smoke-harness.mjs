// Runs docker-smoke.sh --frontend with fake `docker` and `curl` commands, so no container is
// started. Shared by docker-smoke-frontend.test.mjs and docker-smoke-forwarded.test.mjs.
import { spawnSync } from "node:child_process";
import { chmodSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

export const HERE = dirname(fileURLToPath(import.meta.url));
export const SCRIPT = join(HERE, "docker-smoke.sh");
export const INDEX = '<!doctype html><html><body><div id="root"></div></body></html>';
export const OK = '{"status":"ok"}';
// What `nginx -T` prints in the running frontend container: the parts the smoke test checks.
export const NGINX_OK = `map $http_x_forwarded_proto $forwarded_proto {
    default $http_x_forwarded_proto;
    "" $scheme;
}
server {
    location /api/ {
        proxy_set_header X-Forwarded-Proto $forwarded_proto;
        proxy_set_header X-Forwarded-Host $http_x_forwarded_host;
    }
}`;

/** index / route / api: what the frontend port answers ("" = connection error); nginx: `nginx -T`. */
export function smoke(
  t,
  { index = INDEX, route = INDEX, api = OK, backend = OK, frontendUpExit = 0, nginx = NGINX_OK } = {},
) {
  const dir = mkdtempSync(join(tmpdir(), "docker-smoke-frontend-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const bin = join(dir, "bin");
  const calls = join(dir, "calls.log");
  mkdirSync(bin);
  writeFileSync(join(dir, ".env"), "POSTGRES_PASSWORD=x\n");
  writeFileSync(calls, "");
  writeFileSync(join(dir, "nginx-T.txt"), nginx);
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
  *" exec "*frontend*"nginx -T") cat "${join(dir, "nginx-T.txt")}"; exit 0 ;;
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
