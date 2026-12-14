// Values that must agree between files in the frontend's Docker setup.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const read = (path) => readFileSync(new URL(`../../${path}`, import.meta.url), "utf8");

test("frontend/Dockerfile builds with the Node version in frontend/.nvmrc", () => {
  const version = read("frontend/Dockerfile").match(/^ARG NODE_VERSION=(\S+)$/m)?.[1];
  assert.equal(version, read("frontend/.nvmrc").trim());
});

test("Nginx accepts the same request size as the backend", () => {
  const backend = read("backend/src/main/resources/application.properties").match(/max-request-size=(\d+)MB/)?.[1];
  const nginx = read("frontend/nginx.conf").match(/client_max_body_size (\d+)m;/)?.[1];
  assert.ok(backend);
  assert.equal(nginx, backend);
});
