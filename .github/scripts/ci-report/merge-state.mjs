// Which files conflict between a PR and its base, computed with git WITHOUT checking out or executing
// PR code: both commits are fetched into a fresh bare repository and `git merge-tree --write-tree`
// merges them in memory (no work tree, no hooks, no filters from the PR). Also: when GitHub's
// mergeability can be trusted.
import { execFileSync } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { toPrNumber } from "./input.mjs";

const MAX_FILES = 20;
const MAX_NAME = 200;
const GIT_TIMEOUT_MS = 120_000;
// A branch name that cannot be read as an option or a refspec trick.
const SAFE_REF = /^(?!-)(?!.*\.\.)[A-Za-z0-9._/-]{1,200}$/;

/**
 * Output of `git merge-tree --write-tree --name-only --no-messages -z` and its exit code ->
 * { conflicted, files } (exit 0 clean, 1 conflicts) or null when git failed.
 */
export function parseMergeTree(output, exitCode) {
  if (exitCode !== 0 && exitCode !== 1) return null;
  const [, ...names] = Buffer.from(output).toString("utf8").split("\0");
  const files = [];
  for (const raw of names) {
    const name = raw.replace(/[\u0000-\u001f\u007f]/g, "").slice(0, MAX_NAME);
    if (name && !files.includes(name)) files.push(name);
    if (files.length >= MAX_FILES) break;
  }
  return { conflicted: exitCode === 1, files: exitCode === 1 ? files : [] };
}

/** Environment that makes git send the token as a header (never on the command line or in a URL). */
export function gitAuthEnv(token) {
  if (!token) return {};
  const basic = Buffer.from(`x-access-token:${token}`).toString("base64");
  return { GIT_CONFIG_COUNT: "1", GIT_CONFIG_KEY_0: "http.extraheader", GIT_CONFIG_VALUE_0: `AUTHORIZATION: basic ${basic}` };
}

/**
 * Conflicting files between `base` and the PR head (refs/pull/<number>/head) of the repository at
 * `url`. -> string[] (empty when it merges cleanly) or null when unknown (bad input, git failed).
 */
export function conflictingFiles({ url, base, number, token }) {
  let dir;
  try {
    if (typeof base !== "string" || !SAFE_REF.test(base)) return null;
    const pr = toPrNumber(number);
    dir = mkdtempSync(join(tmpdir(), "ci-report-merge-"));
    const env = {
      ...process.env,
      ...gitAuthEnv(token),
      GIT_TERMINAL_PROMPT: "0",
      GIT_CONFIG_NOSYSTEM: "1",
      GIT_CONFIG_GLOBAL: "/dev/null",
    };
    const git = (args) =>
      execFileSync("git", ["-c", "core.hooksPath=/dev/null", ...args], {
        cwd: dir,
        env,
        timeout: GIT_TIMEOUT_MS,
        stdio: ["ignore", "pipe", "pipe"],
      });
    git(["init", "-q", "--bare"]);
    git(["fetch", "-q", "--no-tags", "--", url, `+refs/heads/${base}:refs/ci-report/base`, `+refs/pull/${pr}/head:refs/ci-report/head`]);
    let output;
    let exitCode = 0;
    try {
      output = git(["merge-tree", "--write-tree", "--name-only", "--no-messages", "-z", "refs/ci-report/base", "refs/ci-report/head"]);
    } catch (err) {
      output = err.stdout ?? Buffer.alloc(0);
      exitCode = typeof err.status === "number" ? err.status : -1;
    }
    return parseMergeTree(output, exitCode)?.files ?? null;
  } catch {
    return null;
  } finally {
    if (dir) rmSync(dir, { recursive: true, force: true });
  }
}

/**
 * GitHub's mergeability as the report may use it: without a comparison against the base we cannot
 * tell whether the PR is behind, so "MERGEABLE" is not enough to say green.
 */
export function effectiveMergeability(mergeable, compare) {
  if (mergeable !== "MERGEABLE" && mergeable !== "CONFLICTING") return "UNKNOWN";
  if (mergeable === "MERGEABLE" && !compare) return "UNKNOWN";
  return mergeable;
}
