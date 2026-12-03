// The comment is only green when the PR is actually mergeable.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { summarizeBlockers } from "./blockers.mjs";
import { MARKER, GREEN_TEXT, AGENT_RULE, renderComment } from "./report.mjs";

const api = (name) => JSON.parse(readFileSync(new URL(`./fixtures/api/${name}`, import.meta.url), "utf8"));
const pr = { number: 21, branch: "feature/x", headSha: "3c7e1d2f0000000000000000000000000000abcd" };
const green = () =>
  ["ci", "frontend", "codeql", "gitleaks", "test-guard", "migration-guard", "CodeQL"].map((name) => ({
    name,
    state: "success",
    url: `https://github.com/o/r/actions/runs/1/job/${name}`,
    findings: [],
  }));
const real21 = () => summarizeBlockers({ pullRequest: api("pr21.json").data.repository.pullRequest, compare: api("compare-pr21.json") });

test("all checks green, no blockers, MERGEABLE: exactly the green text", () => {
  assert.equal(renderComment({ pr, checks: green(), blockers: [], mergeability: "MERGEABLE" }), `${MARKER}\n${GREEN_TEXT}\n`);
});

test("all checks green but blockers: never green, every blocker explained and in the agent prompt", () => {
  const { blockers, mergeability } = real21();
  const body = renderComment({ pr, checks: green(), blockers, mergeability });
  assert.ok(!body.includes(GREEN_TEXT));
  assert.match(body, /🚧/);
  assert.match(body, /Hinder för merge/);
  assert.match(body, /AGENTS\.md:49/);
  assert.match(body, /christofferborg/);
  assert.match(body, /Update branch/);
  assert.match(body, /konflikt/i);
  const prompt = body.slice(body.lastIndexOf("```text"));
  assert.equal((prompt.match(/\[merge\]/g) ?? []).length, blockers.length);
  assert.ok(body.trimEnd().endsWith(`${AGENT_RULE}\n\`\`\``));
});

test("all checks green, no blockers, mergeability UNKNOWN: waiting, not green", () => {
  const body = renderComment({ pr, checks: green(), blockers: [], mergeability: "UNKNOWN" });
  assert.ok(!body.includes(GREEN_TEXT));
  assert.match(body, /räknar/i);
});

test("failed checks and blockers are both shown and both in the prompt", () => {
  const checks = green();
  checks[0] = { ...checks[0], state: "failure", findings: [] };
  const { blockers, mergeability } = real21();
  const body = renderComment({ pr, checks, blockers, mergeability });
  assert.match(body, /kontroller misslyckades/);
  assert.match(body, /Hinder för merge/);
  const prompt = body.slice(body.lastIndexOf("```text"));
  assert.match(prompt, /\[ci\]/);
  assert.match(prompt, /\[merge\]/);
});

test("review comment text cannot inject HTML, mentions or break the prompt fence", () => {
  const pull = JSON.parse(JSON.stringify(api("pr21.json").data.repository.pullRequest));
  pull.reviewThreads.nodes[0].comments.nodes[0].body = "Ping @octocat <script>x</script> ```oops```";
  const { blockers, mergeability } = summarizeBlockers({ pullRequest: pull, compare: { behind_by: 0 } });
  const body = renderComment({ pr, checks: green(), blockers, mergeability });
  // Outside code the text is escaped; inside the prompt's code block it is quoted verbatim (inert).
  const outsideCode = body.replace(/^(`{3,})[^\n]*\n[\s\S]*?^\1$/gm, "").replace(/`[^`\n]*`/g, "");
  assert.ok(!outsideCode.includes("<script>"), "no raw HTML outside code");
  assert.ok(outsideCode.includes("&lt;script&gt;"), "shown escaped instead");
  assert.ok(!outsideCode.includes("@octocat"));
  assert.ok(body.trimEnd().endsWith(`${AGENT_RULE}\n\`\`\``), "prompt fence intact");
});

test("without blocker information the old behaviour is unchanged (green when checks pass)", () => {
  assert.equal(renderComment({ pr, checks: green() }), `${MARKER}\n${GREEN_TEXT}\n`);
});
