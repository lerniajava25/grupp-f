// A human can dismiss a false positive in GitHub (Security → Code scanning). The gate then skips
// exactly that result (rule + file + line on the analysed ref) and nothing else.
// Data: real alert #2 from GET /code-scanning/alerts?ref=refs/pull/18/merge (fixtures/alerts-pr18-open.json).
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync, mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { evaluateSarif, dismissedFromAlerts, fetchDismissed } from "./gate.mjs";

const fixturePath = (name) => fileURLToPath(new URL(`./fixtures/${name}`, import.meta.url));
const load = (name) => JSON.parse(readFileSync(fixturePath(name), "utf8"));
const clone = (x) => JSON.parse(JSON.stringify(x));
const GATE = fileURLToPath(new URL("./gate.mjs", import.meta.url));

/** The real alert #2, as it looks after a human dismissed it as a false positive. */
function dismissedAlert2() {
  const [alert] = clone(load("alerts-pr18-open.json"));
  return { ...alert, state: "dismissed", dismissed_reason: "false positive", dismissed_comment: "blob: URL from createObjectURL" };
}

/** main's real SARIF with the xss result moved to line 122, as in PR #18's run. */
function pr18Sarif() {
  const sarif = clone(load("main-full-analysis.sarif"));
  sarif.runs[0].results[0].locations[0].physicalLocation.region.startLine = 122;
  return sarif;
}

test("dismissedFromAlerts: only dismissed alerts, as rule + path + line", () => {
  assert.deepEqual(dismissedFromAlerts(load("alerts-pr18-open.json")), [], "open alerts are not dismissals");
  assert.deepEqual(dismissedFromAlerts([dismissedAlert2()]), [
    { number: 2, ruleId: "js/xss-through-dom", path: "frontend/src/App.tsx", line: 122, reason: "false positive" },
  ]);
});

test("a human-dismissed alert is skipped; other alerts still fail", () => {
  const result = evaluateSarif([pr18Sarif()], { dismissed: dismissedFromAlerts([dismissedAlert2()]) });
  assert.deepEqual(result.problems.map((p) => p.ruleId), ["js/file-access-to-http"]);
  assert.deepEqual(result.dismissed.map((p) => [p.ruleId, p.line, p.dismissal.number]), [["js/xss-through-dom", 122, 2]]);
  assert.equal(result.failed, true);
});

test("when every remaining result is dismissed, the gate passes", () => {
  const sarif = pr18Sarif();
  sarif.runs[0].results = [sarif.runs[0].results[0]];
  const result = evaluateSarif([sarif], { dismissed: dismissedFromAlerts([dismissedAlert2()]) });
  assert.equal(result.problems.length, 0);
  assert.equal(result.failed, false);
});

test("a dismissal for another line or rule does not hide a result", () => {
  const sarif = clone(load("main-full-analysis.sarif")); // xss at line 118
  const dismissed = dismissedFromAlerts([dismissedAlert2()]); // dismissal at line 122
  assert.equal(evaluateSarif([sarif], { dismissed }).problems.length, 2);
  const otherRule = [{ ...dismissed[0], ruleId: "js/xss" }];
  assert.equal(evaluateSarif([pr18Sarif()], { dismissed: otherRule }).problems.length, 2);
});

test("a dismissal never un-fails a diff-restricted SARIF", () => {
  const result = evaluateSarif([load("pr14-diff-restricted.sarif")], { dismissed: dismissedFromAlerts([dismissedAlert2()]) });
  assert.equal(result.failed, true);
});

test("fetchDismissed reads dismissed alerts for the ref through the API", async () => {
  const calls = [];
  const fakeFetch = async (url, init) => {
    calls.push({ url, auth: init.headers.Authorization });
    return { ok: true, status: 200, json: async () => [dismissedAlert2()] };
  };
  const dismissed = await fetchDismissed({ repo: "lerniajava25/grupp-f", ref: "refs/pull/18/merge", token: "t", fetchImpl: fakeFetch });
  assert.equal(dismissed.length, 1);
  assert.equal(calls.length, 1);
  assert.match(calls[0].url, /\/repos\/lerniajava25\/grupp-f\/code-scanning\/alerts\?/);
  assert.match(calls[0].url, /state=dismissed/);
  assert.match(calls[0].url, /ref=refs%2Fpull%2F18%2Fmerge/);
  assert.equal(calls[0].auth, "Bearer t");
});

test("fetchDismissed: API errors mean no dismissals (stricter, never silently green)", async () => {
  const failing = async () => ({ ok: false, status: 403, json: async () => ({}) });
  assert.deepEqual(await fetchDismissed({ repo: "o/r", ref: "refs/heads/main", token: "t", fetchImpl: failing }), []);
  assert.deepEqual(await fetchDismissed({ repo: "o/r", ref: "refs/heads/main", token: "", fetchImpl: failing }), []);
});

test("CLI: --dismissed-file skips the dismissed alert and reports it", () => {
  const dir = mkdtempSync(join(tmpdir(), "codeql-gate-"));
  const sarifFile = join(dir, "pr18.sarif");
  const onlyXss = pr18Sarif();
  onlyXss.runs[0].results = [onlyXss.runs[0].results[0]];
  writeFileSync(sarifFile, JSON.stringify(onlyXss));
  const alertsFile = join(dir, "alerts.json");
  writeFileSync(alertsFile, JSON.stringify([dismissedAlert2()]));

  const run = spawnSync(process.execPath, [GATE, "--dismissed-file", alertsFile, sarifFile], { encoding: "utf8" });
  assert.equal(run.status, 0, run.stdout + run.stderr);
  assert.match(run.stdout, /dismissed by a human \(false positive\): js\/xss-through-dom frontend\/src\/App\.tsx:122 \(alert #2\)/);

  const without = spawnSync(process.execPath, [GATE, sarifFile], { encoding: "utf8", env: { ...process.env, GITHUB_TOKEN: "" } });
  assert.equal(without.status, 1, "without dismissals the alert still fails");
});
