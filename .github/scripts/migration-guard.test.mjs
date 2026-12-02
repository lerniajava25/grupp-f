// Tests for migration-guard.sh: applied Flyway migrations are immutable; fixes go in a new migration.
import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { mkdtempSync, mkdirSync, writeFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const SCRIPT = join(dirname(fileURLToPath(import.meta.url)), "migration-guard.sh");
const MIGRATIONS = "backend/src/main/resources/db/migration";

function repo() {
  const dir = mkdtempSync(join(tmpdir(), "migration-guard-"));
  const git = (...args) => execFileSync("git", args, { cwd: dir, encoding: "utf8" }).trim();
  git("init", "-q", "-b", "main");
  git("config", "user.email", "ci@example.invalid");
  git("config", "user.name", "ci");
  git("config", "commit.gpgsign", "false");
  const write = (path, content) => {
    mkdirSync(join(dir, dirname(path)), { recursive: true });
    writeFileSync(join(dir, path), content);
  };
  const commit = (message) => {
    git("add", "-A");
    git("commit", "-q", "--allow-empty", "-m", message);
    return git("rev-parse", "HEAD");
  };
  write(`${MIGRATIONS}/V1__create_cases.sql`, "CREATE TABLE cases (id BIGINT PRIMARY KEY);\n");
  write(`${MIGRATIONS}/V2__add_title.sql`, "ALTER TABLE cases ADD COLUMN title TEXT;\n");
  write("README.md", "hello\n");
  const base = commit("base");
  git("checkout", "-q", "-b", "pr");
  const run = () => {
    const head = git("rev-parse", "HEAD");
    const r = spawnSync("bash", [SCRIPT, base, head], { cwd: dir, encoding: "utf8" });
    return { status: r.status, out: r.stdout + r.stderr };
  };
  return { dir, git, write, commit, run, cleanup: () => rmSync(dir, { recursive: true, force: true }) };
}

test("passes when a PR only adds a new migration and changes other files", (t) => {
  const r = repo();
  t.after(r.cleanup);
  r.write(`${MIGRATIONS}/V3__fix_title.sql`, "ALTER TABLE cases ALTER COLUMN title SET NOT NULL;\n");
  r.write("README.md", "changed\n");
  r.commit("add V3");
  const { status, out } = r.run();
  assert.equal(status, 0, out);
  assert.match(out, /migration-guard: OK/);
});

test("fails when an existing migration is modified", (t) => {
  const r = repo();
  t.after(r.cleanup);
  r.write(`${MIGRATIONS}/V1__create_cases.sql`, "CREATE TABLE cases (id BIGINT PRIMARY KEY, x INT);\n");
  r.commit("edit V1");
  const { status, out } = r.run();
  assert.equal(status, 1, out);
  assert.match(out, /Existing migrations modified, deleted or renamed in this PR:/);
  assert.match(out, new RegExp(`  - ${MIGRATIONS}/V1__create_cases\\.sql \\(modified\\)`));
  assert.match(out, /::error.*migration-guard:/);
});

test("fails when an existing migration is deleted", (t) => {
  const r = repo();
  t.after(r.cleanup);
  r.git("rm", "-q", `${MIGRATIONS}/V2__add_title.sql`);
  r.commit("delete V2");
  const { status, out } = r.run();
  assert.equal(status, 1, out);
  assert.match(out, new RegExp(`  - ${MIGRATIONS}/V2__add_title\\.sql \\(deleted\\)`));
});

test("fails when an existing migration is renamed, even with identical content", (t) => {
  const r = repo();
  t.after(r.cleanup);
  r.git("mv", `${MIGRATIONS}/V2__add_title.sql`, `${MIGRATIONS}/V2__add_case_title.sql`);
  r.commit("rename V2");
  const { status, out } = r.run();
  assert.equal(status, 1, out);
  assert.match(out, new RegExp(`  - ${MIGRATIONS}/V2__add_title\\.sql \\(renamed to ${MIGRATIONS}/V2__add_case_title\\.sql\\)`));
});

test("fails when an existing migration is moved out of the migration folder", (t) => {
  const r = repo();
  t.after(r.cleanup);
  mkdirSync(join(r.dir, "old"));
  r.git("mv", `${MIGRATIONS}/V1__create_cases.sql`, "old/V1__create_cases.sql");
  r.commit("move V1");
  const { status, out } = r.run();
  assert.equal(status, 1, out);
  assert.match(out, /V1__create_cases\.sql \(renamed to old\/V1__create_cases\.sql\)/);
});

test("has no override: a label or env var cannot make a modified migration pass", (t) => {
  const r = repo();
  t.after(r.cleanup);
  r.write(`${MIGRATIONS}/V1__create_cases.sql`, "-- edited\n");
  r.commit("edit V1");
  const head = r.git("rev-parse", "HEAD");
  const base = r.git("rev-parse", "main");
  const res = spawnSync("bash", [SCRIPT, base, head], {
    cwd: r.dir,
    encoding: "utf8",
    env: { ...process.env, APPROVED: "true", MIGRATION_CHANGE_APPROVED: "true" },
  });
  assert.equal(res.status, 1, res.stdout + res.stderr);
});

test("compares against the merge base, so new migrations on main are not blamed on the PR", (t) => {
  const r = repo();
  t.after(r.cleanup);
  r.write("README.md", "pr change\n");
  r.commit("pr work");
  r.git("checkout", "-q", "main");
  r.write(`${MIGRATIONS}/V2__add_title.sql`, "-- main moved on (not this PR's doing)\n");
  const mainHead = r.commit("main edit");
  r.git("checkout", "-q", "pr");
  const head = r.git("rev-parse", "HEAD");
  const res = spawnSync("bash", [SCRIPT, mainHead, head], { cwd: r.dir, encoding: "utf8" });
  assert.equal(res.status, 0, res.stdout + res.stderr);
});
