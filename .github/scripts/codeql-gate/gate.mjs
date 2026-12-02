// Gate for the `codeql` job: fails on any security alert (any level) and on any error/warning,
// in every SARIF file CodeQL wrote. It also fails if the SARIF is restricted to the pull request
// diff (codeql-action's diff-informed analysis), because then existing alerts are hidden.
//
// A false positive can only pass if a human dismissed that exact alert in GitHub
// (Security → Code scanning → Dismiss). The gate skips results matching such an alert by
// rule + file + line on the analysed ref; everything else still fails.
//
// Usage: node gate.mjs [--repo owner/name --ref <git ref> [--ref <base ref>]] [--dismissed-file alerts.json] <sarif files>
// With --repo/--ref and GITHUB_TOKEN set, dismissed alerts are read from the code scanning API
// for every given ref (the PR's merge ref may not be processed yet, so pass the base branch too).
// Output lines ("warning: <rule> <file>:<line> <message>") are parsed by ci-report.
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const DIFF_RANGE_EXTENSION = /(^|\/)pr-diff-range$/;
const API = process.env.GITHUB_API_URL ?? "https://api.github.com";

function rulesById(run) {
  const byId = new Map();
  const components = [run.tool?.driver, ...(run.tool?.extensions ?? [])];
  for (const component of components) {
    for (const rule of component?.rules ?? []) byId.set(rule.id, rule);
  }
  return byId;
}

function isSecurityRule(rule) {
  const props = rule?.properties ?? {};
  return (props.tags ?? []).includes("security") || props["security-severity"] !== undefined;
}

/** Code scanning API alerts -> dismissals [{ number, ruleId, path, line, reason }] (dismissed only). */
export function dismissedFromAlerts(alerts) {
  return (alerts ?? [])
    .filter((a) => a?.state === "dismissed" && a.rule?.id && a.most_recent_instance?.location?.path)
    .map((a) => ({
      number: a.number,
      ruleId: a.rule.id,
      path: a.most_recent_instance.location.path,
      line: a.most_recent_instance.location.start_line,
      reason: a.dismissed_reason ?? "dismissed",
    }));
}

/** Reads dismissed alerts for `ref`. Any error means no dismissals (stricter, never silently green). */
export async function fetchDismissed({ repo, ref, token, fetchImpl = fetch }) {
  if (!repo || !ref || !token) return [];
  const all = [];
  try {
    for (let page = 1; page <= 10; page++) {
      const params = new URLSearchParams({ state: "dismissed", ref, per_page: "100", page: String(page) });
      const res = await fetchImpl(`${API}/repos/${repo}/code-scanning/alerts?${params}`, {
        headers: {
          Authorization: `Bearer ${token}`,
          Accept: "application/vnd.github+json",
          "X-GitHub-Api-Version": "2022-11-28",
          "User-Agent": "kommunfix-codeql-gate",
        },
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const batch = await res.json();
      all.push(...batch);
      if (batch.length < 100) break;
    }
  } catch (err) {
    console.log(`::warning::codeql-gate: could not read dismissed alerts (${err.message}); none are skipped.`);
    return [];
  }
  return dismissedFromAlerts(all);
}

/**
 * Dismissed alerts for several refs (e.g. the PR's merge ref and its base branch), merged.
 * The PR ref may not be processed yet when the gate runs; a dismissal is per alert, so the base
 * branch's dismissals apply too, still only to results with the same rule + file + line.
 */
export async function fetchDismissedForRefs({ repo, refs, token, fetchImpl = fetch }) {
  const all = [];
  for (const ref of [...new Set(refs ?? [])]) {
    all.push(...(await fetchDismissed({ repo, ref, token, fetchImpl })));
  }
  const seen = new Set();
  return all.filter((d) => {
    const key = `${d.number}|${d.ruleId}|${d.path}|${d.line}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

/** Evaluates parsed SARIF documents -> { problems, dismissed, diffRestricted, failed }. */
export function evaluateSarif(documents, { dismissed: dismissals = [] } = {}) {
  const problems = [];
  const dismissed = [];
  let diffRestricted = false;
  for (const sarif of documents) {
    for (const run of sarif.runs ?? []) {
      if ((run.tool?.extensions ?? []).some((ext) => DIFF_RANGE_EXTENSION.test(ext.name ?? ""))) {
        diffRestricted = true;
      }
      const rules = rulesById(run);
      for (const result of run.results ?? []) {
        const ruleId = result.ruleId ?? result.rule?.id ?? "unknown-rule";
        const rule = rules.get(ruleId);
        const level = result.level ?? rule?.defaultConfiguration?.level ?? "warning";
        const security = isSecurityRule(rule);
        if (!security && level !== "error" && level !== "warning") continue;
        const location = result.locations?.[0]?.physicalLocation;
        const problem = {
          ruleId,
          level,
          security,
          uri: location?.artifactLocation?.uri ?? "unknown",
          line: location?.region?.startLine ?? 1,
          message: (result.message?.text ?? "").replace(/\s+/g, " ").trim(),
        };
        const dismissal = dismissals.find(
          (d) => d.ruleId === problem.ruleId && d.path === problem.uri && d.line === problem.line,
        );
        if (dismissal) dismissed.push({ ...problem, dismissal });
        else problems.push(problem);
      }
    }
  }
  return { problems, dismissed, diffRestricted, failed: diffRestricted || problems.length > 0 };
}

/** Lines for the job log (format understood by ci-report's CodeQL parser). */
export function formatReport({ problems, dismissed = [], diffRestricted }) {
  const lines = dismissed.map(
    (p) => `dismissed by a human (${p.dismissal.reason}): ${p.ruleId} ${p.uri}:${p.line} (alert #${p.dismissal.number})`,
  );
  for (const p of problems) {
    // A security alert reported as "note" still fails the gate; show it as a warning.
    const level = p.level === "error" ? "error" : "warning";
    lines.push(`${level}: ${p.ruleId} ${p.uri}:${p.line} ${p.message}`);
  }
  if (diffRestricted) {
    lines.push(
      "::error::codeql-gate: the SARIF is restricted to the pull request diff (codeql-action/pr-diff-range), " +
        "so existing alerts are hidden. Set CODEQL_ACTION_DIFF_INFORMED_QUERIES=false for the CodeQL steps.",
    );
  }
  lines.push(`CodeQL findings (error/warning/security): ${problems.length}`);
  return lines;
}

/** CLI arguments; --ref may be repeated (e.g. the PR merge ref and the base branch). */
export function parseArgs(argv) {
  const opts = { refs: [], files: [] };
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === "--repo") opts.repo = argv[++i];
    else if (argv[i] === "--ref") opts.refs.push(argv[++i]);
    else if (argv[i] === "--dismissed-file") opts.dismissedFile = argv[++i];
    else opts.files.push(argv[i]);
  }
  return opts;
}

async function main(argv) {
  const opts = parseArgs(argv);
  if (opts.files.length === 0) {
    console.log("::error::codeql-gate: no SARIF files given (did the analysis run?)");
    return 1;
  }
  const dismissed = opts.dismissedFile
    ? dismissedFromAlerts(JSON.parse(readFileSync(opts.dismissedFile, "utf8")))
    : await fetchDismissedForRefs({ repo: opts.repo, refs: opts.refs, token: process.env.GITHUB_TOKEN });
  const result = evaluateSarif(
    opts.files.map((file) => JSON.parse(readFileSync(file, "utf8"))),
    { dismissed },
  );
  for (const line of formatReport(result)) console.log(line);
  return result.failed ? 1 : 0;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  process.exitCode = await main(process.argv.slice(2));
}
