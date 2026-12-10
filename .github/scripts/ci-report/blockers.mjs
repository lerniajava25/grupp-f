// Merge blockers besides required checks: unresolved review conversations (incl. CodeQL's), the branch
// being behind its base, merge conflicts and draft state. Input: the GraphQL pull request (see
// pr-query.graphql), the REST comparison base...head and, optionally, code scanning alerts by number.
// Comment text is untrusted: it is returned as plain text and escaped by the renderer.

const CODE_SCANNING_BOT = "github-advanced-security";
const MAX_TEXT = 500;

const code = (text) => {
  const s = String(text);
  const longest = Math.max(0, ...(s.match(/`+/g) ?? []).map((m) => m.length));
  const fence = "`".repeat(longest + 1);
  return fence + s + fence;
};
const oneLine = (text) => {
  const s = String(text ?? "").replace(/\s+/g, " ").trim();
  return s.length > MAX_TEXT ? `${s.slice(0, MAX_TEXT)}…` : s;
};
const where = (file, line) => (line ? `${file}:${line}` : file);

/** Parses GitHub's code scanning review comment ("## CodeQL / <rule>\n\n<message>\n\n[Show more details](…/code-scanning/N)"). */
export function parseCodeScanningComment(body) {
  const text = String(body ?? "");
  const heading = text.match(/^##\s*([^/\n]+?)\s*\/\s*(.+?)\s*$/m);
  if (!heading) return null;
  const afterHeading = text.slice(heading.index + heading[0].length);
  const message = afterHeading.split(/\[Show more details\]/)[0].trim().replace(/\s+/g, " ");
  const alert = text.match(/\/security\/code-scanning\/(\d+)/);
  return {
    tool: heading[1],
    ruleName: heading[2],
    message,
    alertNumber: alert ? Number(alert[1]) : undefined,
  };
}

function conversationBlocker(thread) {
  const comment = thread.comments?.nodes?.[0] ?? {};
  const author = comment.author?.login ?? "okänd";
  const file = thread.path;
  const line = thread.line ?? thread.originalLine ?? undefined;
  const text = oneLine(comment.body);
  return {
    kind: "conversation",
    title: `Olöst konversation – ${where(file, line)}`,
    file,
    line,
    author,
    url: comment.url,
    explanation: `@${author} skrev: ${text}`,
    fix:
      "Läs kommentaren och gör ändringen (eller svara i tråden). Klicka sedan **Resolve conversation** på PR:en – " +
      "alla konversationer måste vara lösta innan PR:en kan mergas.",
    prompt: `Unresolved review conversation by @${author} on ${where(file, line)}: "${text}" – address it in the code (or reply), then a human resolves the conversation.`,
  };
}

function codeScanningBlocker(thread, parsed, alert) {
  const comment = thread.comments?.nodes?.[0] ?? {};
  const file = thread.path;
  const line = thread.line ?? thread.originalLine ?? undefined;
  const ruleId = alert?.rule?.id;
  const alertUrl = comment.body?.match(/\((https:\/\/github\.com\/[^)\s]+\/security\/code-scanning\/\d+)\)/)?.[1];
  const ruleLabel = ruleId ? `${ruleId}, ${parsed.ruleName}` : parsed.ruleName;
  return {
    kind: "code-scanning-conversation",
    title: `${parsed.tool}-anmärkning – ${ruleId ? `${ruleId} (${parsed.ruleName})` : parsed.ruleName}`,
    file,
    line,
    author: CODE_SCANNING_BOT,
    url: comment.url,
    explanation:
      `${parsed.tool} (${parsed.ruleName}) anmärker: ${parsed.message} ` +
      "Konversationen är olöst och blockerar merge.",
    fix:
      `Rätta koden${alertUrl ? ` (detaljer: ${alertUrl})` : ""}. När ${parsed.tool} inte längre hittar problemet blir ` +
      "tråden inaktuell; klicka då **Resolve conversation**. Avfärda inte larmet för att få grönt.",
    prompt: `${parsed.tool} note (${ruleLabel}): ${parsed.message} in ${where(file, line)} – fix it in the code (do not dismiss the alert); then the conversation can be resolved.`,
  };
}

/** -> { blockers, mergeability } where mergeability is GitHub's MERGEABLE | CONFLICTING | UNKNOWN. */
export function summarizeBlockers({ pullRequest, compare, alerts = {}, conflictFiles = null }) {
  const blockers = [];
  const base = pullRequest.baseRefName ?? "main";
  const branch = pullRequest.headRefName ?? "the PR branch";
  const mergeAndVerify = `Merge origin/${base} into ${branch}`;

  for (const thread of pullRequest.reviewThreads?.nodes ?? []) {
    if (thread.isResolved) continue;
    const comment = thread.comments?.nodes?.[0];
    const parsed = comment?.author?.login === CODE_SCANNING_BOT ? parseCodeScanningComment(comment.body) : null;
    blockers.push(
      parsed ? codeScanningBlocker(thread, parsed, alerts[parsed.alertNumber]) : conversationBlocker(thread),
    );
  }

  if (pullRequest.mergeable === "CONFLICTING") {
    const files = Array.isArray(conflictFiles) ? conflictFiles.map(oneLine).filter(Boolean) : [];
    const fileNote = files.length ? ` Konflikter i: ${files.map(code).join(", ")}.` : "";
    blockers.push({
      kind: "conflict",
      title: `Mergekonflikt med ${base}`,
      explanation:
        `PR:en har mergekonflikter mot ${code(base)}. GitHub kan inte merga den, och PR-kontrollerna ` +
        "(`ci`, `codeql` …) körs inte medan konflikten finns." +
        fileNote,
      fix:
        `Lös konflikten: ${code(`git fetch origin && git merge origin/${base}`)} (eller rebase), rätta de ` +
        "markerade filerna så att båda sidornas ändringar finns kvar, kör `./mvnw verify`, committa och pusha – " +
        "eller använd **Resolve conflicts** på PR:en.",
      prompt: files.length
        ? `${mergeAndVerify}, resolve the conflicts in ${files.join(", ")} keeping both sides' intent, run ./mvnw verify, push.`
        : `${mergeAndVerify}, resolve every conflict keeping both sides' intent, run ./mvnw verify, push.`,
    });
  }

  const behindBy = Number(compare?.behind_by ?? 0);
  if (behindBy > 0) {
    blockers.push({
      kind: "behind",
      title: `Grenen ligger efter ${base}`,
      explanation: `Grenen ligger ${behindBy} commits efter ${code(base)}, så kontrollerna har inte körts mot den senaste koden.`,
      fix:
        "Klicka **Update branch** på PR:en (eller " +
        `${code(`git merge origin/${base}`)} och pusha). Kontrollerna körs om automatiskt.`,
      prompt:
        `The branch ${branch} is ${behindBy} commits behind ${base}, so the checks have not run against the latest ${base}. ` +
        `Either a human clicks Update branch on the PR, or merge origin/${base} into ${branch} ` +
        "(resolve any conflicts keeping both sides' intent), run ./mvnw verify, push.",
    });
  }

  if (pullRequest.isDraft) {
    blockers.push({
      kind: "draft",
      title: "PR:en är ett utkast",
      explanation: "Utkast (draft) kan inte mergas.",
      fix: "Klicka **Ready for review** på PR:en när den är klar.",
      prompt: "The pull request is a draft: a human marks it Ready for review when the work is done.",
    });
  }

  return { blockers, mergeability: pullRequest.mergeable ?? "UNKNOWN" };
}
