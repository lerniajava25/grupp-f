// Gate for the `codeql` job: fails on any security alert (any level) and on any error/warning,
// in every SARIF file CodeQL wrote. It also fails if the SARIF is restricted to the pull request
// diff (codeql-action's diff-informed analysis), because then existing alerts are hidden.
//
// Usage: node .github/scripts/codeql-gate/gate.mjs sarif-results/*.sarif
// Output lines ("warning: <rule> <file>:<line> <message>") are parsed by ci-report.
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const DIFF_RANGE_EXTENSION = /(^|\/)pr-diff-range$/;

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

/** Evaluates parsed SARIF documents -> { problems, diffRestricted, failed }. */
export function evaluateSarif(documents) {
  const problems = [];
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
        problems.push({
          ruleId,
          level,
          security,
          uri: location?.artifactLocation?.uri ?? "unknown",
          line: location?.region?.startLine ?? 1,
          message: (result.message?.text ?? "").replace(/\s+/g, " ").trim(),
        });
      }
    }
  }
  return { problems, diffRestricted, failed: diffRestricted || problems.length > 0 };
}

/** Lines for the job log (format understood by ci-report's CodeQL parser). */
export function formatReport({ problems, diffRestricted }) {
  const lines = problems.map((p) => {
    // A security alert reported as "note" still fails the gate; show it as a warning.
    const level = p.level === "error" ? "error" : "warning";
    return `${level}: ${p.ruleId} ${p.uri}:${p.line} ${p.message}`;
  });
  if (diffRestricted) {
    lines.push(
      "::error::codeql-gate: the SARIF is restricted to the pull request diff (codeql-action/pr-diff-range), " +
        "so existing alerts are hidden. Set CODEQL_ACTION_DIFF_INFORMED_QUERIES=false for the CodeQL steps.",
    );
  }
  lines.push(`CodeQL findings (error/warning/security): ${problems.length}`);
  return lines;
}

function main(files) {
  if (files.length === 0) {
    console.log("::error::codeql-gate: no SARIF files given (did the analysis run?)");
    return 1;
  }
  const result = evaluateSarif(files.map((file) => JSON.parse(readFileSync(file, "utf8"))));
  for (const line of formatReport(result)) console.log(line);
  return result.failed ? 1 : 0;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  process.exitCode = main(process.argv.slice(2));
}
