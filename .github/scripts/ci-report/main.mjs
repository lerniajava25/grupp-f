// Entry point for .github/workflows/ci-report.yml (also runnable locally with --dry-run).
// SECURITY: never checks out or executes PR code. It only reads check runs, job logs, review threads
// and mergeability through the GitHub API and writes one PR comment. All of that text is untrusted.
//
// Local use:  GITHUB_TOKEN=$(gh auth token) GITHUB_REPOSITORY=owner/repo \
//               node .github/scripts/ci-report/main.mjs --pr 7 --dry-run
import { readFileSync } from "node:fs";
import { parseJobLog } from "./parse-log.mjs";
import {
  summarizeRequiredChecks,
  overallState,
  decideAction,
  shouldWaitForCodeScanning,
  codeScanningFinding,
} from "./checks.mjs";
import { summarizeBlockers, parseCodeScanningComment } from "./blockers.mjs";
import { refreshTargets } from "./events.mjs";
import { MARKER, renderComment } from "./report.mjs";
import { toPrNumber, toCommitSha } from "./input.mjs";
import { PR_QUERY } from "./pr-query.mjs";
import { conflictingFiles, effectiveMergeability } from "./merge-state.mjs";

const API = process.env.GITHUB_API_URL ?? "https://api.github.com";
const TOKEN = process.env.GITHUB_TOKEN;
const REPO = process.env.GITHUB_REPOSITORY;
const SERVER = process.env.GITHUB_SERVER_URL ?? "https://github.com";
const BOT_LOGIN = "github-actions[bot]";
const CODE_SCANNING_BOT = "github-advanced-security";
// The code scanning result can arrive after the codeql job: wait up to ~5 minutes for it.
const POLL_ATTEMPTS = 20;
const POLL_INTERVAL_MS = 15_000;
// GitHub computes mergeability lazily; the first query may answer UNKNOWN.
const MERGEABILITY_ATTEMPTS = 4;
const MERGEABILITY_INTERVAL_MS = 5_000;
const MAX_OPEN_PRS = 50;
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

function args(argv) {
  const out = { dryRun: false };
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === "--dry-run") out.dryRun = true;
    else if (argv[i] === "--pr") out.pr = toPrNumber(argv[++i]);
  }
  return out;
}

async function gh(path, { method = "GET", body, raw = false } = {}) {
  const res = await fetch(`${API}${path}`, {
    method,
    headers: {
      Authorization: `Bearer ${TOKEN}`,
      Accept: "application/vnd.github+json",
      "X-GitHub-Api-Version": "2022-11-28",
      "User-Agent": "kommunfix-ci-report",
      ...(body ? { "Content-Type": "application/json" } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (!res.ok) {
    const err = new Error(`${method} ${path} -> HTTP ${res.status}`);
    err.status = res.status;
    throw err;
  }
  if (raw) return res.text();
  return res.status === 204 ? null : res.json();
}

async function paginate(path, pick = (x) => x) {
  const items = [];
  for (let page = 1; page <= 20; page++) {
    const sep = path.includes("?") ? "&" : "?";
    const batch = pick(await gh(`${path}${sep}per_page=100&page=${page}`));
    items.push(...batch);
    if (batch.length < 100) break;
  }
  return items;
}

async function fetchLog(jobId) {
  try {
    return await gh(`/repos/${REPO}/actions/jobs/${jobId}/logs`, { raw: true });
  } catch (err) {
    console.warn(`Could not download log for job ${jobId}: ${err.message}`);
    return null;
  }
}

/** The PR's review threads, draft state and mergeability (retries while GitHub computes it). */
async function fetchPullRequestState(number) {
  const [owner, name] = REPO.split("/");
  let pullRequest;
  for (let attempt = 1; attempt <= MERGEABILITY_ATTEMPTS; attempt++) {
    const res = await gh("/graphql", { method: "POST", body: { query: PR_QUERY, variables: { owner, name, number } } });
    if (res.errors?.length) throw new Error(`GraphQL: ${res.errors.map((e) => e.message).join("; ")}`);
    pullRequest = res.data.repository.pullRequest;
    if (pullRequest.mergeable !== "UNKNOWN") break;
    if (attempt < MERGEABILITY_ATTEMPTS) await sleep(MERGEABILITY_INTERVAL_MS);
  }
  return pullRequest;
}

/** Code scanning alerts referenced by unresolved CodeQL review threads, by number. */
async function fetchThreadAlerts(pullRequest) {
  const alerts = {};
  for (const thread of pullRequest.reviewThreads?.nodes ?? []) {
    const comment = thread.comments?.nodes?.[0];
    if (thread.isResolved || comment?.author?.login !== CODE_SCANNING_BOT) continue;
    const number = parseCodeScanningComment(comment.body)?.alertNumber;
    if (!Number.isSafeInteger(number) || alerts[number]) continue;
    try {
      alerts[number] = await gh(`/repos/${REPO}/code-scanning/alerts/${number}`);
    } catch (err) {
      console.warn(`Could not read code scanning alert ${number}: ${err.message}`);
    }
  }
  return alerts;
}

async function fetchBlockers(pr) {
  const pullRequest = await fetchPullRequestState(pr.number);
  let compare = null;
  try {
    compare = await gh(`/repos/${REPO}/compare/${encodeURIComponent(pr.base.ref)}...${toCommitSha(pr.head.sha)}`);
  } catch (err) {
    console.warn(`Could not compare with ${pr.base.ref}: ${err.message}`);
  }
  const alerts = await fetchThreadAlerts(pullRequest);
  // Which files conflict: fetched into a throw-away bare repository and merged in memory with
  // git merge-tree. PR code is never checked out or executed. null (unknown) on any failure.
  let conflictFiles = null;
  if (pullRequest.mergeable === "CONFLICTING") {
    conflictFiles = conflictingFiles({ url: `${SERVER}/${REPO}.git`, base: pr.base.ref, number: pr.number, token: TOKEN });
    if (conflictFiles === null) console.warn(`PR #${pr.number}: could not list the conflicting files with git.`);
  }
  const summary = summarizeBlockers({ pullRequest, compare, alerts, conflictFiles });
  return { ...summary, mergeability: effectiveMergeability(summary.mergeability, compare) };
}

async function fetchChecks(headSha, { waitForCodeScanning }) {
  const load = async () =>
    summarizeRequiredChecks(await paginate(`/repos/${REPO}/commits/${headSha}/check-runs?filter=all`, (r) => r.check_runs));
  let checks = await load();
  for (let attempt = 1; waitForCodeScanning && shouldWaitForCodeScanning(checks) && attempt <= POLL_ATTEMPTS; attempt++) {
    console.log(`Waiting for the code scanning check (${attempt}/${POLL_ATTEMPTS})…`);
    await sleep(POLL_INTERVAL_MS);
    checks = await load();
  }
  for (const check of checks) {
    check.findings = [];
    if (check.state === "failure" && check.codeScanning) {
      check.findings = [codeScanningFinding(check)];
    } else if (check.state === "failure" && check.jobId) {
      const log = await fetchLog(check.jobId);
      if (log) check.findings = parseJobLog(check.name, log);
    }
  }
  return checks;
}

const findReport = (comments) => comments.find((c) => c.user?.login === BOT_LOGIN && c.body?.startsWith(MARKER));

async function refresh(pr, { waitForCodeScanning, dryRun }) {
  const headSha = toCommitSha(pr.head.sha);
  const checks = await fetchChecks(headSha, { waitForCodeScanning });
  const { blockers, mergeability } = await fetchBlockers(pr);
  const body = renderComment({ pr: { number: pr.number, branch: pr.head.ref, headSha }, checks, blockers, mergeability });
  let existing = findReport(await paginate(`/repos/${REPO}/issues/${pr.number}/comments`));
  const action = decideAction(overallState(checks), Boolean(existing));

  console.log(
    `PR #${pr.number} @ ${headSha.slice(0, 7)}: ${checks.map((c) => `${c.name}=${c.state}`).join(", ")}; ` +
      `mergeable=${mergeability}; blockers=${blockers.map((b) => b.kind).join(",") || "none"} -> ${action}`,
  );
  if (dryRun) {
    console.log("----- comment body (dry run, nothing posted) -----");
    console.log(body);
    return;
  }
  try {
    if (action === "create") {
      // Another run may have created it meanwhile (e.g. schedule + check run): look again.
      existing = findReport(await paginate(`/repos/${REPO}/issues/${pr.number}/comments`));
    }
    if (!existing) {
      await gh(`/repos/${REPO}/issues/${pr.number}/comments`, { method: "POST", body: { body } });
      console.log("Created CI report comment.");
    } else if (existing.body !== body) {
      await gh(`/repos/${REPO}/issues/comments/${existing.id}`, { method: "PATCH", body: { body } });
      console.log("Updated CI report comment.");
    } else {
      console.log("Comment unchanged; nothing to do.");
    }
  } catch (err) {
    // e.g. Dependabot-triggered runs get a read-only token. Not fatal: the checks themselves gate the merge.
    if (err.status === 403) {
      console.log(`::warning::Could not write the CI report comment (${err.message}); token is read-only for this run.`);
      return;
    }
    throw err;
  }
}

async function main() {
  if (!TOKEN || !REPO) throw new Error("GITHUB_TOKEN and GITHUB_REPOSITORY must be set.");
  const opts = args(process.argv.slice(2));

  if (opts.pr) {
    const pr = await gh(`/repos/${REPO}/pulls/${opts.pr}`);
    await refresh(pr, { waitForCodeScanning: false, dryRun: opts.dryRun });
    return;
  }

  const event = JSON.parse(readFileSync(process.env.GITHUB_EVENT_PATH, "utf8"));
  const target = refreshTargets(process.env.GITHUB_EVENT_NAME, event);

  if (target.mode === "skip") {
    console.log("Nothing to refresh for this event.");
    return;
  }

  if (target.mode === "all") {
    const open = (await paginate(`/repos/${REPO}/pulls?state=open`)).slice(0, MAX_OPEN_PRS);
    console.log(`Refreshing ${open.length} open pull request(s).`);
    let failures = 0;
    for (const pr of open) {
      try {
        await refresh(pr, { waitForCodeScanning: false, dryRun: false });
      } catch (err) {
        failures += 1;
        console.log(`::warning::PR #${pr.number}: ${err.message}`);
      }
    }
    if (failures) process.exitCode = 1;
    return;
  }

  // Single PR. Event file data is untrusted: validate it before it is used in any URL.
  const headSha = toCommitSha(target.headSha);
  let pr;
  if (target.number !== undefined && target.number !== null) {
    pr = await gh(`/repos/${REPO}/pulls/${toPrNumber(target.number)}`);
  } else {
    // Fork PRs have no pull_requests entry: match open PRs on the head commit.
    pr = (await paginate(`/repos/${REPO}/pulls?state=open`)).find((p) => p.head.sha === headSha) ?? null;
  }
  if (!pr || pr.state !== "open") {
    console.log("No open pull request for this run; nothing to do.");
    return;
  }
  if (target.staleCheck && pr.head.sha !== headSha) {
    console.log(`Run is for ${headSha}, PR #${pr.number} is now at ${pr.head.sha}; skipping stale run.`);
    return;
  }
  await refresh(pr, { waitForCodeScanning: true, dryRun: false });
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
