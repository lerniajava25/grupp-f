// Tests for the forwarded-header check in `docker-smoke.sh --frontend`. Behind the tunnel Nginx gets
// plain HTTP with X-Forwarded-Proto: https from Cloudflare, and must pass that on to the backend
// instead of its own $scheme (http). No endpoint under /api shows the scheme the backend sees, so
// the smoke test checks the configuration Nginx really runs with (`nginx -T` in the container).
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { NGINX_OK, smoke } from "./docker-smoke-harness.mjs";

test("passes when Nginx passes X-Forwarded-Proto and X-Forwarded-Host on", (t) => {
  const { status, out, calls } = smoke(t);
  assert.equal(status, 0, out);
  assert.match(calls, /docker compose --profile app exec -T frontend nginx -T/);
  assert.match(out, /docker-smoke: OK: Nginx passes X-Forwarded-Proto \(or its own scheme\) and X-Forwarded-Host on/);
});

for (const [name, nginx] of [
  ["Nginx overwrites X-Forwarded-Proto with its own scheme", NGINX_OK.replace("$forwarded_proto;", "$scheme;")],
  ["the map has no fallback for an empty header", NGINX_OK.replace('"" $scheme;', "")],
  ["the map does not pass the incoming value on", NGINX_OK.replace("default $http_x_forwarded_proto;", "default http;")],
  ["X-Forwarded-Host is not passed on", NGINX_OK.replace(/.*X-Forwarded-Host.*\n/, "")],
  ["nginx -T prints nothing", ""],
]) {
  test(`fails when ${name}`, (t) => {
    const { status, out, calls } = smoke(t, { nginx });
    assert.equal(status, 1, out);
    assert.match(out, /::error file=frontend\/Dockerfile::docker-smoke: FAILED: frontend: Nginx does not pass X-Forwarded-Proto/);
    assert.match(calls, /docker compose --profile app down -v/);
  });
}

test("the shipped frontend/nginx.conf has what the smoke test looks for", () => {
  const conf = readFileSync(new URL("../../frontend/nginx.conf", import.meta.url), "utf8");
  for (const line of NGINX_OK.split("\n").filter((l) => /map|default|""|proxy_set_header/.test(l))) {
    assert.ok(conf.includes(line.trim()), `frontend/nginx.conf lacks: ${line.trim()}`);
  }
  assert.doesNotMatch(conf, /X-Forwarded-Proto \$scheme/);
});
