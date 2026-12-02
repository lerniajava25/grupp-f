// Dismissals from several refs: a PR's own ref (refs/pull/N/merge) may not be processed yet when the
// gate runs, so the gate also reads the base branch's dismissals. A dismissal is per alert, and it
// still only skips a result with the same rule + file + line.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { parseArgs, fetchDismissedForRefs, evaluateSarif } from "./gate.mjs";

const fixturePath = (name) => fileURLToPath(new URL(`./fixtures/${name}`, import.meta.url));
const load = (name) => JSON.parse(readFileSync(fixturePath(name), "utf8"));
const clone = (x) => JSON.parse(JSON.stringify(x));

/** Real alert #2 (API shape), dismissed as a false positive, with an instance on `ref`. */
function dismissedAlert2(ref) {
  const [alert] = clone(load("alerts-pr18-open.json"));
  return {
    ...alert,
    state: "dismissed",
    dismissed_reason: "false positive",
    most_recent_instance: { ...alert.most_recent_instance, ref },
  };
}

/** Fake API: answers per ref; PR refs that are not processed yet return no alerts. */
function fakeApi(byRef, calls = []) {
  return async (url) => {
    const ref = new URL(url).searchParams.get("ref");
    calls.push(ref);
    if (byRef[ref] === "error") return { ok: false, status: 500, json: async () => ({}) };
    return { ok: true, status: 200, json: async () => byRef[ref] ?? [] };
  };
}

test("parseArgs: --ref may be given several times; files are the rest", () => {
  assert.deepEqual(parseArgs(["--repo", "o/r", "--ref", "refs/pull/19/merge", "--ref", "refs/heads/main", "a.sarif", "b.sarif"]), {
    repo: "o/r",
    refs: ["refs/pull/19/merge", "refs/heads/main"],
    files: ["a.sarif", "b.sarif"],
  });
  assert.deepEqual(parseArgs(["--ref", "refs/heads/main", "x.sarif"]).refs, ["refs/heads/main"]);
});

test("a dismissal on main is honoured when the PR ref has not been processed yet", async () => {
  const calls = [];
  const dismissed = await fetchDismissedForRefs({
    repo: "lerniajava25/grupp-f",
    refs: ["refs/pull/19/merge", "refs/heads/main"],
    token: "t",
    fetchImpl: fakeApi({ "refs/heads/main": [dismissedAlert2("refs/heads/main")] }, calls),
  });
  assert.deepEqual(calls, ["refs/pull/19/merge", "refs/heads/main"]);
  assert.equal(dismissed.length, 1);

  // PR #19's real situation: App.tsx unchanged, so the xss result is on line 122 as on main.
  const sarif = clone(load("main-full-analysis.sarif"));
  sarif.runs[0].results = [sarif.runs[0].results[0]];
  sarif.runs[0].results[0].locations[0].physicalLocation.region.startLine = 122;
  const result = evaluateSarif([sarif], { dismissed });
  assert.equal(result.failed, false);
  assert.equal(result.dismissed.length, 1);
});

test("a main dismissal does not hide the result if the PR moved it to another line", async () => {
  const dismissed = await fetchDismissedForRefs({
    repo: "o/r",
    refs: ["refs/pull/19/merge", "refs/heads/main"],
    token: "t",
    fetchImpl: fakeApi({ "refs/heads/main": [dismissedAlert2("refs/heads/main")] }),
  });
  const sarif = clone(load("main-full-analysis.sarif")); // xss on line 118
  sarif.runs[0].results = [sarif.runs[0].results[0]];
  assert.equal(evaluateSarif([sarif], { dismissed }).failed, true);
});

test("duplicate refs are queried once; an error on one ref keeps the others", async () => {
  const calls = [];
  const dismissed = await fetchDismissedForRefs({
    repo: "o/r",
    refs: ["refs/heads/main", "refs/heads/main", "refs/pull/1/merge"],
    token: "t",
    fetchImpl: fakeApi({ "refs/heads/main": [dismissedAlert2("refs/heads/main")], "refs/pull/1/merge": "error" }, calls),
  });
  assert.deepEqual(calls, ["refs/heads/main", "refs/pull/1/merge"]);
  assert.equal(dismissed.length, 1);
});

test("no token means no dismissals (stricter, never silently green)", async () => {
  const dismissed = await fetchDismissedForRefs({ repo: "o/r", refs: ["refs/heads/main"], token: "", fetchImpl: fakeApi({}) });
  assert.deepEqual(dismissed, []);
});
