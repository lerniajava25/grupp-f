// Entry point for .github/workflows/ci-report.yml (also runnable locally with --dry-run).
// SECURITY: never checks out or executes PR code. It only reads check runs and job logs through
// the GitHub API and writes one PR comment. Log text is untrusted data.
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
import { MARKER, renderComment } from "./report.mjs";
import { toPrNumber, toCommitSha } from "./input.mjs";

const API = process.env.GITHUB_API_URL ?? "https://api.github.com";
const TOKEN = process.env.GITHUB_TOKEN;
const REPO = process.env.GITHUB_REPOSITORY;
const BOT_LOGIN = "github-actions[bot]";
// The code scanning result can arrive after the codeql job: wait up to ~5 minutes for it.
const POLL_ATTEMPTS = 20;
const POLL_INTERVAL_MS = 15_000;
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

function args(argv) {
  const out = { dryRun: false };
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === "--dry-run") out.dryRun = true;
    else if (argv[i] === "--pr") out.pr = Number(argv[++i]);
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

async function findPullRequest(opts) {
  if (opts.pr) return gh(`/repos/${REPO}/pulls/${opts.pr}`);
  const event = JSON.parse(readFileSync(process.env.GITHUB_EVENT_PATH, "utf8"));
  const run = event.workflow_run;
  if (!run) throw new Error("Not a workflow_run event and no --pr given.");
  // Event file data is untrusted: validate it before it is used in any URL.
  const headSha = toCommitSha(run.head_sha);
  const rawNumber = run.pull_requests?.[0]?.number;
  if (rawNumber !== undefined && rawNumber !== null) {
    return gh(`/repos/${REPO}/pulls/${toPrNumber(rawNumber)}`);
  }
  // Fork PRs have no pull_requests entry: match open PRs on the head commit.
  const open = await paginate(`/repos/${REPO}/pulls?state=open`);
  return open.find((p) => p.head.sha === headSha) ?? null;
}

async function fetchLog(jobId) {
  try {
    return await gh(`/repos/${REPO}/actions/jobs/${jobId}/logs`, { raw: true });
  } catch (err) {
    console.warn(`Could not download log for job ${jobId}: ${err.message}`);
    return null;
  }
}

async function main() {
  if (!TOKEN || !REPO) throw new Error("GITHUB_TOKEN and GITHUB_REPOSITORY must be set.");
  const opts = args(process.argv.slice(2));

  const pr = await findPullRequest(opts);
  if (!pr) {
    console.log("No open pull request for this run; nothing to do.");
    return;
  }
  if (pr.state !== "open" && !opts.dryRun) {
    console.log(`PR #${pr.number} is ${pr.state}; nothing to do.`);
    return;
  }
  const headSha = pr.head.sha;
  if (!opts.pr) {
    const event = JSON.parse(readFileSync(process.env.GITHUB_EVENT_PATH, "utf8"));
    if (event.workflow_run.head_sha !== headSha) {
      console.log(`Run is for ${event.workflow_run.head_sha}, PR #${pr.number} is now at ${headSha}; skipping stale run.`);
      return;
    }
  }

  const fetchChecks = async () =>
    summarizeRequiredChecks(await paginate(`/repos/${REPO}/commits/${headSha}/check-runs?filter=all`, (r) => r.check_runs));
  let checks = await fetchChecks();
  for (let attempt = 1; shouldWaitForCodeScanning(checks) && attempt <= POLL_ATTEMPTS; attempt++) {
    console.log(`Waiting for the code scanning check (${attempt}/${POLL_ATTEMPTS})…`);
    await sleep(POLL_INTERVAL_MS);
    checks = await fetchChecks();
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

  const overall = overallState(checks);
  const body = renderComment({ pr: { number: pr.number, branch: pr.head.ref, headSha }, checks });
  const comments = await paginate(`/repos/${REPO}/issues/${pr.number}/comments`);
  const existing = comments.find((c) => c.user?.login === BOT_LOGIN && c.body?.startsWith(MARKER));
  const action = decideAction(overall, Boolean(existing));

  console.log(`PR #${pr.number} @ ${headSha.slice(0, 7)}: ${checks.map((c) => `${c.name}=${c.state}`).join(", ")} -> ${overall}, action=${action}`);
  if (opts.dryRun) {
    console.log("----- comment body (dry run, nothing posted) -----");
    console.log(body);
    return;
  }

  try {
    if (action === "create") {
      await gh(`/repos/${REPO}/issues/${pr.number}/comments`, { method: "POST", body: { body } });
      console.log("Created CI report comment.");
    } else if (action === "update" && existing.body !== body) {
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

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
