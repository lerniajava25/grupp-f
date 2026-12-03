// Renders the sticky PR comment (Swedish) with an English prompt for an AI agent at the end.
import { overallState } from "./checks.mjs";

export const MARKER = "<!-- kommunfix-ci-report -->";
export const GREEN_TEXT = "✅ Allt grönt – klicka Squash and merge";
export const AGENT_RULE = "Follow AGENTS.md: never modify, delete or skip tests or weaken checks to get green.";
export const MAX_COMMENT_LENGTH = 60000; // GitHub's hard limit is 65536

const MAX_FINDINGS_PER_CHECK = 25;
const MAX_PROMPT_ITEMS = 40;
const STATUS = {
  success: "✅ grön",
  failure: "❌ misslyckades",
  pending: "⏳ körs",
  missing: "⏳ har inte startat",
};
const BT = "`";
const FENCE3 = BT.repeat(3);

/**
 * Makes untrusted text safe as markdown: code spans are kept verbatim; elsewhere HTML is escaped,
 * stray backticks are escaped and @mentions are neutralised.
 */
export function safe(text) {
  const s = String(text ?? "");
  const spans = /(`+)(?!`)([\s\S]*?[^`])\1(?!`)/g;
  let out = "";
  let last = 0;
  for (const m of s.matchAll(spans)) {
    out += escapeText(s.slice(last, m.index)) + m[0];
    last = m.index + m[0].length;
  }
  return out + escapeText(s.slice(last));
}

function escapeText(t) {
  return t
    .replace(/\\/g, "\\\\")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/`/g, "\\`")
    .replace(/@(?=[\w-])/g, "@\u200b");
}

function longestRun(text) {
  return Math.max(0, ...(text.match(/`+/g) ?? []).map((m) => m.length));
}

function codeSpan(text) {
  const t = String(text).replace(/\n/g, " ");
  const fence = BT.repeat(longestRun(t) + 1);
  const pad = t.startsWith(BT) || t.endsWith(BT) ? " " : "";
  return fence + pad + t + pad + fence;
}

function fencedBlock(lines) {
  const text = lines.join("\n");
  const fence = BT.repeat(Math.max(4, longestRun(text) + 1));
  return fence + "\n" + text + "\n" + fence;
}

function renderFinding(f, index) {
  const parts = ["#### " + index + ". " + safe(f.title)];
  if (f.file) parts.push("📄 " + codeSpan(f.line ? f.file + ":" + f.line : f.file));
  parts.push("**Varför:** " + safe(f.explanation));
  parts.push("**Så här fixar du:** " + safe(f.fix));
  if (f.details && f.details.length) {
    parts.push("<details><summary>Loggutdrag</summary>\n\n" + fencedBlock(f.details) + "\n\n</details>");
  }
  return parts.join("\n\n");
}

function checkHeading(check) {
  return "### ❌ " + codeSpan(check.name) + (check.url ? " · [öppna jobbloggen](" + check.url + ")" : "");
}

function renderCheckSection(check) {
  const findings = check.findings ?? [];
  if (findings.length === 0) {
    return checkHeading(check) + "\n\nFelet kunde inte tolkas automatiskt – öppna jobbloggen för detaljer.";
  }
  const shown = findings.slice(0, MAX_FINDINGS_PER_CHECK).map((f, i) => renderFinding(f, i + 1));
  if (findings.length > MAX_FINDINGS_PER_CHECK) {
    shown.push("… och " + (findings.length - MAX_FINDINGS_PER_CHECK) + " fel till – se jobbloggen.");
  }
  return checkHeading(check) + "\n\n" + shown.join("\n\n");
}

function promptItems(failed) {
  const items = [];
  for (const c of failed) {
    const findings = c.findings ?? [];
    if (findings.length === 0) {
      items.push(
        "[" + c.name + "] The check failed but the error could not be parsed automatically; read the job log: " +
          (c.url ?? "(no link)"),
      );
    }
    for (const f of findings) items.push("[" + c.name + "] " + f.prompt);
  }
  return items;
}

function renderBlocker(b, index) {
  const parts = ["#### " + index + ". " + safe(b.title)];
  const where = b.file ? codeSpan(b.line ? b.file + ":" + b.line : b.file) : "";
  const who = b.author ? safe("@" + b.author) : "";
  const meta = [where && "📄 " + where, who].filter(Boolean).join(" · ");
  if (meta) parts.push(meta + (b.url ? " · [öppna](" + b.url + ")" : ""));
  parts.push("**Varför:** " + safe(b.explanation));
  parts.push("**Så här fixar du:** " + safe(b.fix));
  return parts.join("\n\n");
}

function renderBlockersSection(blockers) {
  return "### 🚧 Hinder för merge\n\n" + blockers.map((b, i) => renderBlocker(b, i + 1)).join("\n\n");
}

function renderPrompt(pr, failed, maxItems, blockers = []) {
  const items = [...promptItems(failed), ...blockers.map((b) => "[merge] " + b.prompt)];
  const listed = items.slice(0, maxItems).map((item, i) => i + 1 + ". " + item);
  if (items.length > maxItems) {
    listed.push("… and " + (items.length - maxItems) + " more problems: see the CI report comment and the job logs.");
  }
  const sha = pr.headSha ? ", commit " + pr.headSha.slice(0, 7) : "";
  const intro = failed.length
    ? "The required CI checks on PR #" + pr.number + " (branch " + (pr.branch ?? "?") + sha + ") failed. "
    : "PR #" + pr.number + " (branch " + (pr.branch ?? "?") + sha + ") cannot be merged yet. ";
  const text = [
    intro +
      "Fix every problem below on this branch, then run the same checks locally before pushing: " +
      "./mvnw verify from the repo root, and in frontend/: npm ci, npm run lint, npm run build.",
    "",
    ...listed,
    "",
    AGENT_RULE,
  ]
    .join("\n")
    .replace(/`{3,}/g, "'''");
  return (
    "---\n\n### 🤖 Prompt till AI-agent\n\nKopiera och klistra in i din AI-agent:\n\n" +
    FENCE3 + "text\n" + text + "\n" + FENCE3
  );
}

/**
 * Builds the whole comment body. Green only when every required check passed, nothing else blocks
 * the merge (blockers) and GitHub says the PR is MERGEABLE. Without blocker information (older
 * callers) mergeability is assumed known and fine.
 */
export function renderComment({ pr, checks, blockers = [], mergeability = "MERGEABLE" }) {
  const overall = overallState(checks);
  if (overall === "success" && blockers.length === 0 && mergeability === "MERGEABLE") {
    return MARKER + "\n" + GREEN_TEXT + "\n";
  }

  const failed = checks.filter((c) => c.state === "failure");
  const done = checks.filter((c) => c.state === "success" || c.state === "failure").length;
  const blockerNote = blockers.length ? " · " + blockers.length + " hinder för merge" : "";
  let title;
  if (overall === "failure") {
    title = "## ❌ " + failed.length + " av " + checks.length + " kontroller misslyckades" + blockerNote;
  } else if (blockers.length) {
    title = "## 🚧 Inte redo att mergas – " + blockers.length + " hinder";
  } else if (overall === "pending") {
    title = "## ⏳ Kontrollerna körs…";
  } else {
    title = "## ⏳ GitHub räknar fortfarande ut om PR:en går att merga…";
  }
  const sha = pr.headSha ? " · commit " + codeSpan(pr.headSha.slice(0, 7)) : "";
  const intro = "PR #" + pr.number + sha + " · den här kommentaren uppdateras automatiskt vid varje körning.";
  const rows = checks.map((c) => {
    const log = c.state === "failure" && c.url ? " – [logg](" + c.url + ")" : "";
    return "| " + codeSpan(c.name) + " | " + (STATUS[c.state] ?? c.state) + log + " |";
  });
  const table = ["| Kontroll | Status |", "|---|---|", ...rows].join("\n");

  const head = [MARKER, title, intro, table].join("\n\n");
  const names = (list) => list.map((c) => codeSpan(c.name)).join(", ") || "–";
  const waitingLists =
    "**Klara:** " + names(checks.filter((c) => c.state === "success")) +
    "\n\n**Väntar på:** " + names(checks.filter((c) => c.state !== "success"));

  if (overall !== "failure" && blockers.length === 0) {
    if (overall === "pending") {
      return (
        head + "\n\n" + waitingLists +
        "\n\nInga fel hittills (" + done + " av " + checks.length + " klara). " +
        "Kommentaren byts mot ett grönt besked när alla kontroller är klara.\n"
      );
    }
    return (
      head +
      "\n\nAlla kontroller är gröna, men GitHub räknar fortfarande ut om PR:en går att merga (t.ex. konflikter). " +
      "Kommentaren uppdateras automatiskt.\n"
    );
  }

  // Fit within GitHub's limit; the prompt (ending with the AGENTS.md rule) must always survive.
  let prompt = renderPrompt(pr, failed, MAX_PROMPT_ITEMS, blockers);
  if (prompt.length > MAX_COMMENT_LENGTH / 3) prompt = renderPrompt(pr, failed, 10, blockers);
  const blockersSection = blockers.length ? renderBlockersSection(blockers) : "";
  const pendingSection = overall === "pending" ? waitingLists : "";
  const budget =
    MAX_COMMENT_LENGTH - head.length - prompt.length - blockersSection.length - pendingSection.length - 300;
  const sections = [];
  let used = 0;
  let omitted = 0;
  for (const c of failed) {
    const full = renderCheckSection(c);
    const short = checkHeading(c) + "\n\nFör många fel för att visa här – se jobbloggen.";
    const section = used + full.length <= budget ? full : short;
    if (used + section.length <= budget) {
      sections.push(section);
      used += section.length + 2;
    } else {
      omitted += 1;
    }
  }
  if (omitted) sections.push("… " + omitted + " misslyckade kontroller till – se jobbloggarna.");
  if (pendingSection) sections.push(pendingSection);
  if (blockersSection) sections.push(blockersSection);
  return head + "\n\n" + sections.join("\n\n") + "\n\n" + prompt + "\n";
}
