import { test } from "node:test";
import assert from "node:assert/strict";
import { MARKER, GREEN_TEXT, AGENT_RULE, MAX_COMMENT_LENGTH, renderComment } from "./report.mjs";

const pr = { number: 42, branch: "feature/x", headSha: "0123456789abcdef" };
const url = (id) => `https://github.com/o/r/actions/runs/1/job/${id}`;

const spotless = {
  check: "ci",
  kind: "spotless",
  title: "Spotless – formatering",
  file: "backend/src/main/java/se/kommunfix/Ugly.java",
  explanation: "Koden följer inte formatet.",
  fix: "Kör `./mvnw spotless:apply` och committa.",
  prompt: "Formatting violation in backend/src/main/java/se/kommunfix/Ugly.java: run ./mvnw spotless:apply.",
  details: [],
};
const eslint = {
  check: "frontend",
  kind: "eslint",
  title: "ESLint – @typescript-eslint/no-unused-vars",
  file: "frontend/src/App.tsx",
  line: 2,
  explanation: "Variabeln används aldrig.",
  fix: "Ta bort den.",
  prompt: "ESLint error in frontend/src/App.tsx:2: remove the unused variable.",
  details: [],
};

const checks = (overrides = {}) =>
  ["ci", "frontend", "codeql", "gitleaks", "test-guard"].map((name, i) => ({
    name,
    state: "success",
    url: url(i + 1),
    findings: [],
    ...overrides[name],
  }));

test("all green: exactly the green message (plus the hidden marker)", () => {
  const body = renderComment({ pr, checks: checks() });
  assert.ok(body.startsWith(MARKER));
  assert.equal(body.replace(MARKER, "").trim(), GREEN_TEXT);
  assert.equal(GREEN_TEXT, "✅ Allt grönt – klicka Squash and merge");
});

test("failure: status table, Swedish sections and the agent prompt last", () => {
  const body = renderComment({
    pr,
    checks: checks({
      ci: { state: "failure", findings: [spotless] },
      frontend: { state: "failure", findings: [eslint] },
      codeql: { state: "pending" },
    }),
  });
  assert.ok(body.startsWith(MARKER));
  assert.match(body, /2 av 5 kontroller misslyckades/);
  assert.match(body, /\| `ci` \| ❌/);
  assert.match(body, /\| `codeql` \| ⏳/);
  assert.match(body, /\| `gitleaks` \| ✅/);
  assert.match(body, /Ugly\.java/);
  assert.match(body, /frontend\/src\/App\.tsx:2/);
  assert.match(body, /\*\*Varför:\*\*/);
  assert.match(body, /\*\*Så här fixar du:\*\*/);
  assert.match(body, new RegExp(url(1).replace(/[.*+?^${}()|[\]\\/]/g, "\\$&")));
  // English prompt for an AI agent, listing every failure, ending with the AGENTS.md rule.
  assert.equal(AGENT_RULE, "Follow AGENTS.md: never modify, delete or skip tests or weaken checks to get green.");
  const promptStart = body.lastIndexOf("```text");
  assert.ok(promptStart > body.indexOf("Ugly.java"), "prompt comes after the findings");
  const prompt = body.slice(promptStart);
  assert.match(prompt, /PR #42/);
  assert.match(prompt, /\[ci\] Formatting violation/);
  assert.match(prompt, /\[frontend\] ESLint error/);
  assert.ok(body.trimEnd().endsWith(`${AGENT_RULE}\n\`\`\``), "comment ends with the rule");
});

test("pending without failures: progress message, not green", () => {
  const body = renderComment({ pr, checks: checks({ codeql: { state: "pending" }, ci: { state: "missing" } }) });
  assert.ok(!body.includes(GREEN_TEXT));
  assert.match(body, /⏳/);
  assert.ok(!body.includes("```text"), "no agent prompt when nothing failed");
});

test("failed check without parsed findings still links to its log", () => {
  const body = renderComment({ pr, checks: checks({ gitleaks: { state: "failure", findings: [] } }) });
  assert.match(body, /gitleaks/);
  assert.match(body, /job\/4/);
});

test("text from logs cannot inject markdown, HTML or @mentions", () => {
  const evil = {
    ...eslint,
    title: "ESLint – rule `x` <img src=x> @octocat",
    explanation: "Meddelande: @octocat <script>alert(1)</script> ``` fence",
    details: ["line with ``` inside", "@octocat"],
  };
  const body = renderComment({ pr, checks: checks({ frontend: { state: "failure", findings: [evil] } }) });
  const outsideCode = body.replace(/^(`{3,})[^\n]*\n[\s\S]*?^\1$/gm, "").replace(/`[^`\n]*`/g, "");
  assert.ok(!outsideCode.includes("@octocat"), "mentions only inside code");
  assert.ok(!body.includes("<script>"));
  assert.ok(!body.includes("<img"));
  const fences = body.match(/^`{4,}/gm) ?? [];
  assert.ok(fences.length >= 2, "details use a longer fence than any backtick run inside");
});

test("very long reports are truncated below GitHub's comment limit", () => {
  const many = Array.from({ length: 500 }, (_, i) => ({
    ...spotless,
    file: `backend/src/main/java/se/kommunfix/F${i}.java`,
    details: Array.from({ length: 30 }, () => "x".repeat(200)),
  }));
  const body = renderComment({ pr, checks: checks({ ci: { state: "failure", findings: many } }) });
  assert.ok(body.length <= MAX_COMMENT_LENGTH);
  assert.ok(body.trimEnd().endsWith(`${AGENT_RULE}\n\`\`\``), "rule survives truncation");
});
