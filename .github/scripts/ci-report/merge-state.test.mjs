// Conflicting files from `git merge-tree` (fetch only, never a checkout or PR code), and when a PR's
// mergeability can be trusted.
// Fixtures (real output from this repository):
// - merge-tree-conflict.txt: `git merge-tree --write-tree --name-only --no-messages -z` of main
//   (ba8ad6f) and PR #44's head before its merge (1616f42), exit code 1, conflict in docs/api-images.md
// - merge-tree-clean.txt: the same for two commits that merge cleanly, exit code 0
// Stored as text with each NUL written as a line break (a text file, not a binary one); the test
// turns the line breaks back into NULs, so the parser sees git's exact -z output.
import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmSync, writeFileSync, mkdirSync, existsSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { parseMergeTree, conflictingFiles, effectiveMergeability, gitAuthEnv } from "./merge-state.mjs";

const fixture = (name) =>
  Buffer.from(readFileSync(new URL(`./fixtures/${name}`, import.meta.url), "utf8").replaceAll("\n", "\0"));

test("a real conflict: the conflicting files are listed", () => {
  assert.deepEqual(parseMergeTree(fixture("merge-tree-conflict.txt"), 1), {
    conflicted: true,
    files: ["docs/api-images.md"],
  });
});

test("a clean merge has no conflicting files", () => {
  assert.deepEqual(parseMergeTree(fixture("merge-tree-clean.txt"), 0), { conflicted: false, files: [] });
});

test("any other exit code means git failed: no answer rather than a wrong one", () => {
  assert.equal(parseMergeTree(Buffer.from("fatal: not a valid object name\n"), 128), null);
});

test("file names are untrusted: control characters are dropped, the list is capped and deduplicated", () => {
  const names = ["a.md", "a.md", "b\nc.md", ...Array.from({ length: 40 }, (_, i) => `f${i}.txt`)];
  const out = Buffer.from(["0".repeat(40), ...names, ""].join("\0"));
  const { files } = parseMergeTree(out, 1);
  assert.equal(files[0], "a.md");
  assert.equal(files.filter((f) => f === "a.md").length, 1);
  assert.ok(files.every((f) => !/[\u0000-\u001f]/.test(f)));
  assert.ok(files.length <= 20);
});

// ---------------------------------------------------------------- real git, local repositories only

function git(cwd, ...args) {
  return execFileSync("git", args, {
    cwd,
    encoding: "utf8",
    env: { ...process.env, GIT_AUTHOR_NAME: "t", GIT_AUTHOR_EMAIL: "t@example.invalid", GIT_COMMITTER_NAME: "t", GIT_COMMITTER_EMAIL: "t@example.invalid" },
  });
}

/** An "origin" with main and refs/pull/7/head, like GitHub. Returns its path. */
function origin(t, { conflict }) {
  const dir = mkdtempSync(join(tmpdir(), "merge-state-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const write = (path, text) => {
    mkdirSync(join(dir, dirname(path)), { recursive: true });
    writeFileSync(join(dir, path), text);
  };
  git(dir, "init", "-q", "-b", "main");
  write("docs/api.md", "line 1\nline 2\nline 3\n");
  write("README.md", "readme\n");
  git(dir, "add", "-A");
  git(dir, "commit", "-q", "-m", "base");
  git(dir, "checkout", "-q", "-b", "feature");
  write("docs/api.md", "line 1\nfeature line\nline 3\n");
  write("hook-would-run.sh", "#!/bin/sh\ntouch PWNED\n");
  git(dir, "add", "-A");
  git(dir, "commit", "-q", "-m", "feature");
  git(dir, "update-ref", "refs/pull/7/head", "HEAD");
  git(dir, "checkout", "-q", "main");
  write(conflict ? "docs/api.md" : "README.md", conflict ? "line 1\nmain line\nline 3\n" : "readme 2\n");
  git(dir, "commit", "-q", "-am", "main");
  return dir;
}

test("with real git: fetches base and the PR head and lists the conflicting file", (t) => {
  const repo = origin(t, { conflict: true });
  const result = conflictingFiles({ url: repo, base: "main", number: 7 });
  assert.deepEqual(result, ["docs/api.md"]);
  assert.ok(!existsSync(join(repo, "PWNED")), "no PR code was executed");
});

test("with real git: a clean merge gives an empty list", (t) => {
  const repo = origin(t, { conflict: false });
  assert.deepEqual(conflictingFiles({ url: repo, base: "main", number: 7 }), []);
});

test("unsafe inputs are refused before git runs", () => {
  assert.equal(conflictingFiles({ url: "/nowhere", base: "main;rm -rf /", number: 7 }), null);
  assert.equal(conflictingFiles({ url: "/nowhere", base: "--upload-pack=evil", number: 7 }), null);
  assert.equal(conflictingFiles({ url: "/nowhere", base: "main", number: "7 && x" }), null);
  assert.equal(conflictingFiles({ url: "/nowhere", base: "main", number: 7 }), null, "git failure -> null");
});

test("the token goes to git through the environment, never on the command line", () => {
  const env = gitAuthEnv("tok-123");
  assert.equal(env.GIT_CONFIG_COUNT, "1");
  assert.equal(env.GIT_CONFIG_KEY_0, "http.extraheader");
  assert.equal(env.GIT_CONFIG_VALUE_0, `AUTHORIZATION: basic ${Buffer.from("x-access-token:tok-123").toString("base64")}`);
  assert.deepEqual(gitAuthEnv(undefined), {});
});

// ---------------------------------------------------------------- stale green

test("without a comparison against main the PR is never reported green", () => {
  assert.equal(effectiveMergeability("MERGEABLE", null), "UNKNOWN");
  assert.equal(effectiveMergeability("MERGEABLE", { behind_by: 0 }), "MERGEABLE");
  assert.equal(effectiveMergeability("CONFLICTING", null), "CONFLICTING");
  assert.equal(effectiveMergeability(undefined, { behind_by: 0 }), "UNKNOWN");
});
