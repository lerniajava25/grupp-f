// Parses GitHub Actions job logs from KommunFix's required checks into findings:
// which check failed, where (file/line), why (plain Swedish) and how to fix it.
// No dependencies. Log text is untrusted: it is returned as data, never executed.

const TIMESTAMP = /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d+)?Z ?/;
const ANSI = /\u001b\[[0-9;]*[A-Za-z]/g;
const ECHOED_SCRIPT = /^\u001b\[36;1m/; // GitHub prints a step's script source in cyan
// One test's result from node --test (spec or TAP) or Vitest. Its name may quote any message below.
const TEST_RESULT = /^\s*(?:##\[\w+\])?\s*(?:[✔✖✓✗×﹣▶]\s|(?:not )?ok (?:\d+|-) |# Subtest: )/u;
const MAX_DETAILS = 15;
const MAX_LINE = 300;

/** Strips BOM, timestamps, ANSI codes, step headers and echoed script source. */
export function cleanLog(raw) {
  const out = [];
  let inStepHeader = false;
  for (let line of String(raw ?? "").replace(/^\ufeff/, "").split(/\r?\n/)) {
    line = line.replace(/^\ufeff/, "").replace(TIMESTAMP, "");
    if (ECHOED_SCRIPT.test(line)) continue;
    line = line.replace(ANSI, "").replace(/\s+$/, "");
    if (line.startsWith("##[group]Run ")) {
      inStepHeader = true;
      continue;
    }
    if (inStepHeader) {
      if (line.startsWith("##[endgroup]")) inStepHeader = false;
      continue;
    }
    if (line.startsWith("##[group]") || line.startsWith("##[endgroup]")) continue;
    out.push(line);
  }
  return out;
}

/** Turns a failed job's log into findings. Always returns at least one finding. */
export function parseJobLog(check, raw) {
  const lines = cleanLog(raw);
  const parsers = PARSERS[check] ?? Object.values(PARSERS).flat();
  const output = lines.filter((l) => !TEST_RESULT.test(l));
  const findings = [];
  for (const parse of parsers) findings.push(...parse(output, check));
  if (findings.length > 0) return findings.map((f) => ({ details: [], ...f, check }));
  return [unknown(lines, check)];
}

// ---------------------------------------------------------------- helpers

const clip = (s) => (s.length > MAX_LINE ? `${s.slice(0, MAX_LINE)}…` : s);
const code = (s) => {
  const text = String(s);
  const longest = Math.max(0, ...(text.match(/`+/g) ?? []).map((m) => m.length));
  const fence = "`".repeat(longest + 1);
  const pad = text.startsWith("`") || text.endsWith("`") ? " " : "";
  return `${fence}${pad}${text}${pad}${fence}`;
};
const where = (file, line) => (line ? `${file}:${line}` : file);
// setup-node's problem matchers prefix ESLint/tsc output lines with "##[error]" in the raw log.
const stripAnnotation = (line) => line.replace(/^##\[(?:error|warning|notice)\]/, "");
const pct = (ratio) => `${Math.round(Number(ratio) * 100)} %`;

/** /home/runner/work/<repo>/<repo>/frontend/x.ts -> frontend/x.ts */
export function toRepoPath(path) {
  return path.replace(/^.*?\/work\/[^/]+\/[^/]+\//, "");
}

function mavenModule(lines) {
  for (const l of lines) {
    const m = l.match(/ on project ([\w.-]+)/);
    if (m) return m[1].replace(/^kommunfix-/, "");
  }
  return "backend";
}

function classToPath(fqn, module, sourceSet = "main") {
  const parts = fqn.split(".");
  const idx = parts.findIndex((p) => /^[A-Z]/.test(p));
  const cls = idx >= 0 ? parts.slice(0, idx + 1) : parts;
  cls[cls.length - 1] = cls[cls.length - 1].replace(/\$.*/, "");
  return `${module}/src/${sourceSet}/java/${cls.join("/")}.java`;
}

function dedupe(findings) {
  const seen = new Set();
  return findings.filter((f) => {
    const key = `${f.kind}|${f.file}|${f.line}|${f.title}|${f.explanation}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

// ---------------------------------------------------------------- backend (ci)

function spotless(lines) {
  const start = lines.findIndex((l) => l.includes("The following files had format violations:"));
  if (start < 0) return [];
  const module = mavenModule(lines.slice(start, start + 1));
  const findings = [];
  let current = null;
  for (const l of lines.slice(start + 1)) {
    if (/Run 'mvn spotless:apply'/.test(l) || !l.startsWith("[ERROR]")) break;
    const file = l.match(/^\[ERROR\] {5}(\S.*)$/);
    if (file) {
      const path = `${module}/${file[1]}`;
      current = {
        kind: "spotless",
        title: "Spotless – formatering",
        file: path,
        explanation:
          "Filen följer inte projektets kodformat (google-java-format, AOSP-stil). " +
          "Spotless stoppar bygget vid minsta formateringsavvikelse.",
        fix:
          "Kör `./mvnw spotless:apply` i repo-roten, granska ändringen och committa. " +
          "Ändra inte formateringsreglerna.",
        prompt: `Spotless formatting violation in ${path}: run ./mvnw spotless:apply from the repo root and commit the result.`,
        details: [],
      };
      findings.push(current);
    } else if (current && current.details.length < MAX_DETAILS) {
      current.details.push(clip(l.replace(/^\[ERROR\] {9}/, "").replace(/·/g, " ")));
    }
  }
  return findings;
}

const COUNTERS = { lines: "rader", branches: "grenar", instructions: "instruktioner", methods: "metoder", classes: "klasser", complexity: "komplexitet" };

function jacoco(lines) {
  const findings = [];
  for (const l of lines) {
    const m = l.match(/Rule violated for bundle (\S+): (\w+) covered ratio is ([\d.]+), but expected minimum is ([\d.]+)/);
    if (!m) continue;
    const [, bundle, counter, actual, required] = m;
    const what = COUNTERS[counter] ?? counter;
    findings.push({
      kind: "jacoco",
      title: `JaCoCo – för låg testtäckning (${what})`,
      explanation:
        `Testtäckningen för ${code(bundle)} är ${pct(actual)} (${what}), men minst ${pct(required)} krävs. ` +
        "Ny kod saknar tester.",
      fix:
        "Skriv meningsfulla tester för koden som saknar täckning (TDD: test först). " +
        "Rapporten finns som artefakten `jacoco-report` på CI-körningen, eller lokalt i " +
        "`backend/target/site/jacoco/index.html` efter `./mvnw verify`. " +
        "Sänk aldrig gränsen och lägg inte till undantag.",
      prompt:
        `JaCoCo ${counter} coverage for ${bundle} is ${pct(actual).replace(" ", "")} but at least ` +
        `${pct(required).replace(" ", "")} is required: add meaningful tests for the uncovered code ` +
        "(see the jacoco-report artifact or backend/target/site/jacoco/index.html). Do not lower the threshold.",
    });
  }
  return findings;
}

const SEVERITY = { Scariest: "högsta", Scary: "hög", Troubling: "medel", "Of Concern": "låg", High: "hög", Medium: "medel", Low: "låg" };

function spotbugs(lines) {
  const module = mavenModule(lines);
  const findings = [];
  const re =
    /^\[ERROR\] (High|Medium|Low|Scariest|Scary|Troubling|Of Concern): (.+?) \[([\w.$]+)\] (?:At|In) [\w$]+\.java(?::\[lines? (\d+)(?:-\d+)?\])? ([A-Z][A-Z0-9_]+)$/;
  for (const l of lines) {
    const m = l.match(re);
    if (!m) continue;
    const [, severity, message, cls, lineNo, pattern] = m;
    const file = classToPath(cls, module);
    const line = lineNo ? Number(lineNo) : undefined;
    findings.push({
      kind: "spotbugs",
      title: `SpotBugs – ${pattern}`,
      file,
      line,
      explanation: `SpotBugs hittade en trolig bugg (prioritet ${SEVERITY[severity] ?? severity}): ${code(message)}`,
      fix:
        `Rätta koden så att felet försvinner. Sök på ${code(pattern)} i SpotBugs dokumentation ` +
        "(https://spotbugs.readthedocs.io/en/latest/bugDescriptions.html) för en förklaring. " +
        "Lägg inte till undantag i `backend/spotbugs-exclude.xml` (kräver mänskligt godkännande).",
      prompt: `SpotBugs ${pattern} (${severity}) in ${where(file, line)}: ${message}. Fix the code; do not add exclusions to backend/spotbugs-exclude.xml.`,
    });
  }
  return dedupe(findings);
}

function archunit(lines) {
  const module = mavenModule(lines);
  const findings = [];
  const seen = new Set();
  lines.forEach((l, i) => {
    const m = l.match(/Architecture Violation \[Priority: \w+\] - Rule '(.+)' was violated \((\d+) times?\):/);
    if (!m || seen.has(m[1])) return;
    seen.add(m[1]);
    const [, rule, times] = m;
    const body = [];
    for (const next of lines.slice(i + 1)) {
      if (/^\s*at /.test(next) || /^\[(ERROR|INFO|WARNING)\]/.test(next) || next.trim() === "") break;
      body.push(next.trim());
    }
    const located = body
      .map((b) => {
        const loc = b.match(/^(?:- )?\w+ <([^>]+)>.* in \((\w+\.java):(\d+)\)$/);
        return loc ? { fqn: loc[1], line: Number(loc[3]) } : null;
      })
      .filter(Boolean);
    const first = located.find((x) => x.line > 0) ?? located[0];
    const file = first ? classToPath(first.fqn.replace(/\.<?[\w$]+>?\(.*$/, ""), module) : undefined;
    const line = first?.line || undefined;
    const details = body.slice(0, MAX_DETAILS).map(clip);
    const base = { kind: "archunit", file, line, details };

    if (/repositor/i.test(rule)) {
      const controller = first ? first.fqn.split("(")[0].split(".").filter((p) => /^[A-Z]/.test(p))[0] : "controllern";
      findings.push({
        ...base,
        title: "ArchUnit – controller använder repository direkt",
        explanation:
          `${code(controller)} använder ett repository direkt (${times} ställen). Controllers ska bara ` +
          "prata med en service; affärslogik och dataåtkomst hör hemma i servicelagret.",
        fix:
          "Låt controllern anropa en service (t.ex. en ny `…Service`) som i sin tur använder repositoryt. " +
          "Ändra inte ArchUnit-regeln.",
        prompt: `ArchUnit: ${controller} in ${where(file, line)} accesses a repository directly (${times} violations). Move the data access into a service and let the controller call the service. Do not change the architecture rule.`,
      });
    } else if (/cycles?/i.test(rule)) {
      const chain = [];
      for (const b of body) {
        const s = b.match(/service '([^']+)'/);
        if (s && /^(Cycle detected:|service ')/.test(b.replace(/^Cycle detected: /, "Cycle detected:"))) chain.push(s[1]);
        if (/^\d+\. Dependencies of/.test(b)) break;
      }
      const cycle = chain.length ? chain.join(" → ") : "två eller flera paket";
      findings.push({
        ...base,
        title: "ArchUnit – cykel mellan paket",
        explanation:
          `Tjänstepaketen beror på varandra i en cykel: ${code(cycle)}. ` +
          "Paketen under `se.kommunfix` får bara bero på varandra åt ett håll.",
        fix:
          "Bryt cykeln: flytta det gemensamma till ett eget paket, vänd beroendet med ett interface, " +
          "eller låt bara det ena paketet anropa det andra. Ändra inte ArchUnit-regeln.",
        prompt: `ArchUnit: dependency cycle between service packages (${chain.join(" -> ") || "see log"}), starting at ${where(file, line)}. Break the cycle (extract shared code, invert the dependency with an interface). Do not change the architecture rule.`,
      });
    } else if (/spring ai/i.test(rule)) {
      findings.push({
        ...base,
        title: "ArchUnit – Spring AI används utanför se.kommunfix.ai",
        explanation:
          "Kod utanför paketet `se.kommunfix.ai` använder Spring AI direkt. AI-leverantören ska kunna bytas, " +
          "så Spring AI får bara användas i AI-tjänsten.",
        fix: "Flytta koden som använder Spring AI till `se.kommunfix.ai` och låt övriga paket anropa ett eget interface där.",
        prompt: `ArchUnit: Spring AI is used outside se.kommunfix.ai at ${where(file, line)}. Move that code into se.kommunfix.ai behind an interface. Do not change the architecture rule.`,
      });
    } else {
      findings.push({
        ...base,
        title: "ArchUnit – arkitekturregel bruten",
        explanation: `Arkitekturregeln ${code(rule)} bryts (${times} ställen).`,
        fix: "Ändra koden så att den följer regeln. Ändra inte ArchUnit-regeln.",
        prompt: `ArchUnit rule "${rule}" is violated (${times} times), e.g. at ${where(file, line)}. Change the code to follow the rule.`,
      });
    }
  });
  return findings;
}

function testFailures(lines) {
  const module = mavenModule(lines);
  const classes = new Map();
  for (const l of lines) {
    const m = l.match(/<<< (?:FAILURE|ERROR)! -- in ([\w.$]+)$/);
    if (m) classes.set(m[1].split(".").pop(), m[1]);
  }
  const findings = [];
  let section = null;
  let current = null;
  for (const l of lines) {
    if (/^\[ERROR\] (Failures|Errors): ?$/.test(l)) {
      section = l.includes("Errors") ? "error" : "failure";
      current = null;
      continue;
    }
    if (!section) continue;
    if (/^\[(INFO|WARNING)\]/.test(l) || /^\[ERROR\] (Tests run|Failed to execute)/.test(l)) {
      section = null;
      current = null;
      continue;
    }
    const m = l.match(/^\[ERROR\] {2,}([\w$]+)\.([\w$]+)(?:\(.*?\))?:(\d+) ?(.*)$/);
    if (m) {
      const [, cls, method, lineNo, message] = m;
      if (message.startsWith("Architecture Violation")) {
        current = null;
        continue;
      }
      const fqn = classes.get(cls) ?? cls;
      const file = classToPath(fqn, module, "test");
      current = {
        kind: "test-failure",
        title: `Test misslyckas – ${cls}.${method}`,
        file,
        line: Number(lineNo),
        explanation:
          section === "error"
            ? `Testet ${code(`${cls}.${method}`)} kastar ett oväntat fel: ${code(message)}`
            : `Testet ${code(`${cls}.${method}`)} misslyckas: koden beter sig inte som testet kräver.`,
        fix:
          "Ändra produktionskoden så att testet går igenom. Ändra, ta bort eller hoppa inte över testet " +
          "(se AGENTS.md). Kör `./mvnw verify` lokalt.",
        prompt: `Test ${cls}.${method} fails at ${file}:${lineNo}${message ? ` (${message})` : ""}: fix the production code, not the test.`,
        details: message ? [clip(message)] : [],
      };
      findings.push(current);
    } else if (current && !l.startsWith("[") && current.details.length < MAX_DETAILS && l.trim()) {
      current.details.push(clip(l));
    }
  }
  return findings;
}

function compileErrors(lines) {
  // javac errors appear twice (compiler output + Maven summary); continuation lines like
  // "symbol: class X" come with or without an "[ERROR]" prefix. Merge both occurrences.
  const byKey = new Map();
  let current = null;
  for (const l of lines) {
    const m = l.match(/^\[ERROR\] (\/\S+\.java):\[(\d+),(\d+)\] (.+)$/);
    if (m) {
      const file = toRepoPath(m[1]);
      const key = `${file}:${m[2]}:${m[4]}`;
      current = byKey.get(key) ?? { file, line: Number(m[2]), message: m[4], details: [] };
      byKey.set(key, current);
      continue;
    }
    const extra = l.match(/^(?:\[ERROR\])?\s+((?:symbol|location|required|found|reason):.*)$/);
    if (extra && current) {
      const detail = clip(extra[1].trim());
      if (!current.details.includes(detail)) current.details.push(detail);
    } else {
      current = null;
    }
  }
  return [...byKey.values()].map(({ file, line, message, details }) => {
    const context = details.length ? ` (${details.join("; ")})` : "";
    return {
      kind: "compile",
      title: "Kompileringsfel (Java)",
      file,
      line,
      explanation: `Koden går inte att kompilera: ${code(message + context)}`,
      fix:
        "Rätta kompileringsfelet (t.ex. saknad import, fel paketnamn eller ett API som ändrats vid en " +
        "beroendeuppgradering) och kör `./mvnw verify` lokalt. Ligger felet i en befintlig testfil krävs " +
        "mänskligt godkännande (etiketten `tests-change-approved`).",
      prompt: `Java compilation error in ${file}:${line}: ${message}${context}.`,
      details,
    };
  });
}

function repoHygiene(lines) {
  const findings = [];
  const idea = [];
  for (const l of lines) {
    let m = l.match(/repo-hygiene: tracked IDE file: (.+)$/);
    if (m) {
      idea.push(m[1].trim());
      continue;
    }
    m = l.match(/repo-hygiene: package\.json outside frontend\/: (.+)$/);
    if (m) {
      const file = m[1].trim();
      const dir = file.includes("/") ? file.slice(0, file.lastIndexOf("/")) : "";
      findings.push({
        kind: "package-json-outside-frontend",
        title: "Frontend ligger utanför frontend/",
        file,
        explanation:
          `Det finns en ${code("package.json")} i ${code(dir || "repo-roten")}. Frontend-koden måste ligga i ` +
          "`frontend/` – annars körs inte CI:s frontend-jobb (lint, test, build).",
        fix: dir
          ? `Flytta mappen med historik: \`git rm frontend/README.md\` (om den bara innehåller platshållaren) och sedan \`git mv ${dir} frontend\`. Committa.`
          : "Flytta `package.json`, `package-lock.json` och källkoden till `frontend/` med `git mv`. Committa.",
        prompt: `A package.json exists outside frontend/ (${file}). Move the frontend project into frontend/ with git mv${dir ? ` (git mv ${dir} frontend)` : ""} so CI's frontend job runs.`,
      });
      continue;
    }
    m = l.match(/repo-hygiene: H2 dependency in (.+):(\d+)$/);
    if (m) {
      const [, file, line] = m;
      findings.push({
        kind: "h2-dependency",
        title: "H2 får inte användas",
        file,
        line: Number(line),
        explanation:
          `${code(where(file, line))} lägger till H2 (${code("com.h2database")}). Projektet testar aldrig mot en ` +
          "minnesdatabas: H2 saknar PostGIS och beter sig annorlunda än PostgreSQL, så testerna kan bli gröna " +
          "trots att koden inte fungerar mot den riktiga databasen.",
        fix:
          "Ta bort H2-beroendet. Repository- och integrationstester använder Testcontainers med den riktiga " +
          "`postgis/postgis`-imagen (samma som i `docker-compose.yml`). Nya beroenden kräver mänskligt godkännande.",
        prompt: `repo-hygiene: H2 is declared as a dependency in ${where(file, line)}. Remove it. Repository/integration tests must use Testcontainers with the real postgis/postgis image, never H2 or another in-memory database (AGENTS.md). Adding a dependency (e.g. Testcontainers) needs human approval.`,
      });
      continue;
    }
    m = l.match(/repo-hygiene: forbidden ddl-auto value '([\w-]+)' in (.+):(\d+)$/);
    if (m) {
      const [, value, file, line] = m;
      findings.push({
        kind: "ddl-auto",
        title: `ddl-auto=${value} är förbjudet`,
        file,
        line: Number(line),
        explanation:
          `${code(where(file, line))} sätter Hibernates ${code("ddl-auto")} till ${code(value)}. Då skapar eller ` +
          "ändrar Hibernate databasschemat själv, vid sidan av Flyway – schemat blir olika i olika miljöer och " +
          "kan förstöra data.",
        fix:
          "Sätt `spring.jpa.hibernate.ddl-auto` till `validate` (eller `none`). Schemaändringar görs bara som en " +
          "ny Flyway-migration i `backend/src/main/resources/db/migration`. Schemaändringar kräver mänskligt godkännande.",
        prompt: `repo-hygiene: ${where(file, line)} sets Hibernate ddl-auto to ${value}. Set spring.jpa.hibernate.ddl-auto to validate (or none); schema changes go only through a new Flyway migration in backend/src/main/resources/db/migration (AGENTS.md; schema changes need human approval).`,
      });
      continue;
    }
    if (/(?:repo-hygiene|frontend-check): missing frontend\/package\.json/.test(l)) {
      findings.push({
        kind: "missing-frontend-package-json",
        title: "frontend/package.json saknas",
        file: "frontend/package.json",
        explanation:
          "`frontend/` innehåller kod men ingen `package.json`. CI:s frontend-jobb körs bara när " +
          "`frontend/package.json` finns, så frontend-koden testas inte.",
        fix: "Lägg frontend-projektets `package.json` och `package-lock.json` direkt i `frontend/` (inte i en undermapp) och committa.",
        prompt: "frontend/ contains code but no frontend/package.json. Put the frontend project's package.json and package-lock.json directly in frontend/ so CI's frontend job runs.",
      });
    }
  }
  if (idea.length) {
    findings.unshift({
      kind: "tracked-idea",
      title: "IDE-filer (.idea/) är incheckade",
      file: idea[0],
      explanation:
        `IntelliJ-filer är incheckade i git (${idea.length} st). De är personliga inställningar och ` +
        "skapar konflikter mellan teammedlemmar; `.gitignore` täcker redan `.idea/`.",
      fix: "Kör `git rm -r --cached .idea` (filerna finns kvar lokalt) och committa.",
      prompt: `IDE files are tracked in git (${idea.join(", ")}). Run git rm -r --cached .idea and commit; .gitignore already excludes .idea/.`,
      details: idea.slice(0, MAX_DETAILS),
    });
  }
  return findings;
}

// ---------------------------------------------------------------- frontend

const ESLINT_RULES = {
  "no-unused-vars": ["Något deklareras eller importeras men används aldrig.", "Ta bort den oanvända variabeln/importen (eller använd den)."],
  "@typescript-eslint/no-unused-vars": ["Något deklareras eller importeras men används aldrig.", "Ta bort den oanvända variabeln/importen (eller använd den)."],
  "@typescript-eslint/no-explicit-any": ["Typen `any` stänger av typkontrollen.", "Ange en riktig typ i stället för `any`."],
  "react-hooks/rules-of-hooks": ["En React-hook anropas villkorligt eller utanför en komponent.", "Anropa hooks bara på toppnivå i komponenter/egna hooks."],
  "react-hooks/exhaustive-deps": ["En hook saknar beroenden i sin beroendelista.", "Lägg till de saknade beroendena (eller strukturera om koden)."],
  "react-refresh/only-export-components": ["Filen exporterar annat än komponenter, vilket bryter hot reload.", "Flytta övriga exporter till en egen fil."],
};

function ruleDocs(rule) {
  if (rule.startsWith("@typescript-eslint/")) return `https://typescript-eslint.io/rules/${rule.split("/")[1]}/`;
  if (!rule.includes("/")) return `https://eslint.org/docs/latest/rules/${rule}`;
  return null;
}

function eslint(lines) {
  const findings = [];
  let file = null;
  for (const raw of lines) {
    const l = stripAnnotation(raw);
    const header = l.match(/^(\/\S.*\.(?:[cm]?[jt]sx?|vue|svelte|json|css|html))$/);
    if (header) {
      file = toRepoPath(header[1]);
      continue;
    }
    if (!file) continue;
    const m = l.match(/^\s+(\d+):(\d+)\s+(error|warning)\s+(.+?)(?:\s{2,}(\S+))?$/);
    if (!m) {
      if (l.trim() === "" || /^✖/.test(l.trim())) continue;
      file = null;
      continue;
    }
    const [, lineNo, col, level, message, rule = "parse-error"] = m;
    if (level !== "error") continue;
    const [why, how] = ESLINT_RULES[rule] ?? [`ESLint-regeln ${code(rule)} bryts.`, "Rätta koden enligt regeln."];
    const docs = ruleDocs(rule);
    findings.push({
      kind: "eslint",
      title: `ESLint – ${rule}`,
      file,
      line: Number(lineNo),
      explanation: `${why} ESLint säger: ${code(message)} (kolumn ${col}).`,
      fix:
        `${how} Kör \`npm run lint\` i \`frontend/\`${docs ? ` (regeln: ${docs})` : ""}. ` +
        "Stäng inte av regeln med `eslint-disable` eller i `eslint.config.js`.",
      prompt: `ESLint ${rule} in ${file}:${lineNo}: ${message}. Fix the code; do not disable the rule.`,
    });
  }
  return findings;
}

const TS_CODES = {
  TS6133: ["Något deklareras men används aldrig.", "Ta bort den oanvända deklarationen/importen eller använd den."],
  TS6196: ["En typ deklareras men används aldrig.", "Ta bort den oanvända typen eller använd den."],
  TS2322: ["Värdet har fel typ jämfört med vad som deklarerats (typerna stämmer inte).", "Ändra värdet eller typen så att de stämmer."],
  TS2345: ["Ett argument har fel typ för funktionen.", "Skicka ett värde av rätt typ."],
  TS2339: ["Egenskapen finns inte på typen.", "Kontrollera stavning och typen, eller utöka typen korrekt."],
  TS2304: ["Namnet finns inte (saknad import eller felstavning).", "Lägg till importen eller rätta namnet."],
  TS2307: ["Modulen eller filen hittas inte.", "Rätta sökvägen, eller installera paketet med `npm install <paket>` och committa `package-lock.json`."],
  TS7006: ["En parameter saknar typ (implicit `any`).", "Ange parameterns typ."],
  TS18047: ["Värdet kan vara `null`.", "Hantera `null` (t.ex. med en kontroll) innan värdet används."],
  TS18048: ["Värdet kan vara `undefined`.", "Hantera `undefined` (t.ex. med en kontroll) innan värdet används."],
};

function tsc(lines) {
  const findings = [];
  for (const raw of lines) {
    const l = stripAnnotation(raw);
    const m = l.match(/^(\S.*?)\((\d+),(\d+)\): error (TS\d+): (.+)$/);
    if (!m) continue;
    const [, path, lineNo, , tsCode, message] = m;
    const file = path.startsWith("/") ? toRepoPath(path) : `frontend/${path.replace(/^\.\//, "")}`;
    const [why, how] = TS_CODES[tsCode] ?? ["TypeScript-kompilatorn hittade ett typfel.", "Rätta typfelet i koden."];
    findings.push({
      kind: "tsc",
      title: `TypeScript – ${tsCode}`,
      file,
      line: Number(lineNo),
      explanation: `${why} Kompilatorn säger: ${code(message)}`,
      fix: `${how} Kör \`npm run build\` i \`frontend/\` lokalt. Tysta inte felet med \`any\`, \`@ts-ignore\` eller en lösare \`tsconfig\`.`,
      prompt: `TypeScript ${tsCode} in ${file}:${lineNo}: ${message}. Fix the types properly (no any, no @ts-ignore, no tsconfig changes).`,
    });
  }
  return dedupe(findings);
}

function npm(lines) {
  const text = lines.join("\n");
  if (/`npm ci` can only install packages when your package\.json and package-lock\.json/.test(text)) {
    const details = lines.map((l) => l.match(/^npm error ((?:Missing|Invalid): .+)$/)?.[1]).filter(Boolean);
    return [
      {
        kind: "npm-lockfile-out-of-sync",
        title: "npm ci – package-lock.json är inte i synk",
        file: "frontend/package-lock.json",
        explanation:
          "`package.json` och `package-lock.json` stämmer inte överens, så `npm ci` vägrar installera. " +
          "Oftast har ett beroende lagts till eller ändrats utan att låsfilen committats.",
        fix: "Kör `npm install` i `frontend/` och committa den uppdaterade `package-lock.json` tillsammans med `package.json`.",
        prompt: `npm ci failed: frontend/package.json and frontend/package-lock.json are out of sync${details.length ? ` (${details.join("; ")})` : ""}. Run npm install in frontend/ and commit the updated package-lock.json.`,
        details: details.slice(0, MAX_DETAILS),
      },
    ];
  }
  if (/The `npm ci` command can only install with an existing package-lock\.json/.test(text)) {
    return [
      {
        kind: "npm-missing-lockfile",
        title: "npm ci – package-lock.json saknas",
        file: "frontend/package-lock.json",
        explanation: "`npm ci` kräver en incheckad `package-lock.json` för reproducerbara byggen, men den saknas.",
        fix: "Kör `npm install` i `frontend/` för att skapa `package-lock.json` och committa den. Ligger frontend-projektet i fel mapp? Flytta det till `frontend/`.",
        prompt: "npm ci failed because frontend/package-lock.json is missing. Run npm install in frontend/ and commit package-lock.json.",
      },
    ];
  }
  if (/npm error enoent.*package\.json/i.test(text)) {
    return [
      {
        kind: "missing-frontend-package-json",
        title: "frontend/package.json saknas",
        file: "frontend/package.json",
        explanation: "npm hittar ingen `package.json` i `frontend/`.",
        fix: "Lägg frontend-projektets `package.json` och `package-lock.json` direkt i `frontend/` och committa.",
        prompt: "npm could not find frontend/package.json. Put the frontend project's package.json and package-lock.json directly in frontend/.",
      },
    ];
  }
  return [];
}

// ---------------------------------------------------------------- frontend job checks

const SCRIPT_EXAMPLES = {
  lint: '"lint": "eslint ."',
  test: '"test": "vitest run"',
  build: '"build": "tsc -b && vite build"',
};

function frontendCheck(lines) {
  const findings = [];
  const seen = new Set();
  for (const l of lines) {
    // From frontend-check.sh, or from `npm run <script>` itself when the script is missing.
    const m =
      l.match(/frontend-check: missing npm script "([\w:-]+)" in frontend\/package\.json/) ??
      l.match(/^npm error Missing script: "([\w:-]+)"/);
    if (!m || seen.has(m[1])) continue;
    seen.add(m[1]);
    const script = m[1];
    const example = SCRIPT_EXAMPLES[script];
    findings.push({
      kind: "frontend-script-missing",
      title: `npm-skriptet "${script}" saknas i frontend/package.json`,
      file: "frontend/package.json",
      explanation:
        "CI kör alltid lint, test och build för frontend och misslyckas om något av skripten saknas. " +
        `Skriptet ${code(script)} finns inte i \`frontend/package.json\`.`,
      fix:
        (example ? `Lägg till ${code(example)} under \`scripts\` i \`frontend/package.json\`` : `Lägg till skriptet ${code(script)} i \`frontend/package.json\``) +
        (script === "test" ? " och minst ett test (projektet använder Vitest + Testing Library)." : ".") +
        " Ta inte bort kontrollen ur CI.",
      prompt: `frontend/package.json has no "${script}" script; CI always runs lint, test and build. Add it${example ? ` (e.g. ${example})` : ""}${script === "test" ? " together with at least one real test" : ""}.`,
    });
  }
  return findings;
}

function vitest(lines) {
  const findings = [];
  const seen = new Set();
  lines.forEach((l, i) => {
    const m = l.match(/^\s*FAIL\s+(\S+?)(?: > (.+)| \[ .+ \])\s*$/);
    if (!m) return;
    const [, path, name] = m;
    const key = `${path}|${name ?? ""}`;
    if (seen.has(key)) return;
    seen.add(key);
    const file = path.startsWith("/") ? toRepoPath(path) : `frontend/${path}`;
    const rest = lines.slice(i + 1);
    const message = (rest.find((x) => x.trim() !== "") ?? "").trim();
    let line;
    const frame = [];
    for (let j = 0; j < rest.length; j++) {
      const x = rest[j];
      if (/^\s*FAIL\s/.test(x) || /^⎯{3,}/.test(x)) break;
      const loc = x.match(/❯ (?:\S+ )?((?:src|test|tests)\/\S+?):(\d+):\d+/);
      if (loc && line === undefined) {
        line = Number(loc[2]);
        for (const y of rest.slice(j + 1)) {
          if (!/^\s+(?:\d+\||\|)/.test(y)) break;
          frame.push(clip(y.replace(/\s+$/, "")));
        }
      }
    }
    const title = name ? `Vitest – ${name}` : `Vitest – testfilen ${path} kunde inte köras`;
    findings.push({
      kind: "vitest",
      title,
      file,
      line,
      explanation: name
        ? `Testet ${code(name)} misslyckas: ${code(clip(message))}`
        : `Testfilen kunde inte laddas eller köras: ${code(clip(message))}`,
      fix:
        "Ändra produktionskoden så att testet går igenom. Ändra, ta bort eller hoppa inte över testet " +
        "(se AGENTS.md). Kör `npm test` i `frontend/` lokalt.",
      prompt: `Vitest ${name ? `test "${name}"` : `file ${path}`} fails at ${where(file, line)}: ${clip(message)} — fix the production code, not the test.`,
      details: [clip(message), ...frame].slice(0, MAX_DETAILS),
    });
  });
  return findings;
}

// ---------------------------------------------------------------- maven-enforcer-plugin

function enforcer(lines) {
  const findings = [];
  let project = "kommunfix";
  for (const l of lines) {
    const p = l.match(/maven-enforcer-plugin.* on project ([\w.-]+):/);
    if (p) project = p[1];
  }
  const file = project === "kommunfix" ? "pom.xml" : `${project.replace(/^kommunfix-/, "")}/pom.xml`;
  lines.forEach((l, i) => {
    const m = l.match(/Rule \d+: [\w.]*?\.?(\w+) failed with message:/);
    if (!m) return;
    const rule = m[1];
    const messageLines = [];
    for (const next of lines.slice(i + 1)) {
      if (/^\[ERROR\] (?:-> \[Help|Rule \d+:)/.test(next) || !next.startsWith("[ERROR]")) break;
      const text = next.replace(/^\[ERROR\] ?/, "").trim();
      if (text) messageLines.push(text);
    }
    const message = messageLines.join(" ") || "(inget meddelande)";
    if (rule === "RequireJavaVersion") {
      findings.push({
        kind: "enforcer-java",
        title: "Fel Java-version – Java 25 krävs",
        file,
        explanation: `Bygget kräver JDK 25 men kördes med en äldre Java. Maven säger: ${code(message)}`,
        fix:
          "Välj JDK 25: i IntelliJ File → Project Structure → SDK → Download JDK → välj 25 (t.ex. Temurin). " +
          "I terminalen: låt `JAVA_HOME` peka på JDK 25 och kör `./mvnw verify` igen. I CI ska `java-version` " +
          "i `.github/workflows/ci.yml` vara 25. Sänk inte kravet i `pom.xml`.",
        prompt: `The build requires JDK 25 but ran on an older Java (${message}). Use JDK 25 (JAVA_HOME / IntelliJ project SDK, java-version 25 in CI); do not lower the requirement in pom.xml.`,
      });
    } else if (rule === "RequireMavenVersion") {
      findings.push({
        kind: "enforcer-maven",
        title: "Fel Maven-version",
        file,
        explanation: `Bygget kräver samma Maven-version som Maven-wrappern. Maven säger: ${code(message)}`,
        fix:
          "Kör alltid via Maven-wrappern: `./mvnw` (Windows: `mvnw.cmd`) i stället för en lokalt installerad " +
          "`mvn`. I IntelliJ: Settings → Build Tools → Maven → Maven home path → Use Maven wrapper. Sänk inte kravet.",
        prompt: `The build requires the Maven version of the Maven wrapper (${message}). Run ./mvnw instead of mvn; do not lower the requirement in pom.xml.`,
      });
    } else {
      findings.push({
        kind: "enforcer",
        title: `maven-enforcer-plugin – ${rule}`,
        file,
        explanation: `Enforcer-regeln ${code(rule)} stoppade bygget: ${code(message)}`,
        fix: "Rätta det regeln kräver (se meddelandet). Ta inte bort eller försvaga regeln i `pom.xml`.",
        prompt: `maven-enforcer-plugin rule ${rule} failed: ${message}. Fix what the rule requires; do not remove or weaken the rule.`,
      });
    }
  });
  return findings;
}

// ---------------------------------------------------------------- docker compose

function compose(lines) {
  const findings = [];
  for (const l of lines) {
    const m = l.match(/compose-check: (.+)$/);
    if (!m || m[1].startsWith("OK")) continue;
    const message = m[1].replace(/validating \S*docker-compose\.ya?ml: /, "").trim();
    const yamlLine = message.match(/\bL(\d+)\.C\d+/);
    const badKey = message.match(/^([\w.-]+) (?:false schema|additional properties? .* not allowed)/);
    const missingVar = message.match(/required variable (\w+) is missing a value/);
    let explanation;
    if (/yaml/i.test(message)) {
      explanation = `\`docker-compose.yml\` är inte giltig YAML (ofta fel indrag eller ett saknat \`:\`): ${code(message)}`;
    } else if (badKey) {
      explanation = `Nyckeln ${code(badKey[1])} är inte tillåten i Compose-filen (felstavad eller okänd nyckel).`;
    } else if (missingVar) {
      explanation = `Variabeln ${code(missingVar[1])} krävs av \`docker-compose.yml\` men har inget värde.`;
    } else {
      explanation = `\`docker-compose.yml\` är ogiltig: ${code(message)}`;
    }
    findings.push({
      kind: "compose",
      title: "docker compose – ogiltig docker-compose.yml",
      file: "docker-compose.yml",
      line: yamlLine ? Number(yamlLine[1]) : undefined,
      explanation,
      fix:
        "Rätta `docker-compose.yml` och kontrollera lokalt med `docker compose config -q` " +
        "(läser värden från `.env`, se `.env.example`). " +
        (missingVar ? "Lägg till variabeln i `.env.example` (utan riktigt värde). " : "") +
        "Riktiga hemligheter hör aldrig hemma i filen.",
      prompt: `docker compose config -q fails for docker-compose.yml${yamlLine ? ` (line ${yamlLine[1]})` : ""}: ${message}. Fix docker-compose.yml and validate with docker compose config -q.`,
    });
  }
  return findings;
}

// ---------------------------------------------------------------- other checks

function testGuard(lines) {
  const start = lines.findIndex((l) => l.startsWith("Existing test files modified, deleted or moved in this PR:"));
  if (start < 0) return [];
  const files = [];
  for (const l of lines.slice(start + 1)) {
    const m = l.match(/^\s+- (.+)$/);
    if (!m) break;
    files.push(m[1].trim());
  }
  return [
    {
      kind: "test-guard",
      title: "test-guard – befintliga tester har ändrats",
      file: files[0],
      explanation:
        "PR:en ändrar, flyttar eller tar bort befintliga testfiler. Befintliga tester beskriver hur koden " +
        "ska fungera och får bara ändras när kraven ändras – och då med mänskligt godkännande via etiketten " +
        "`tests-change-approved`.",
      fix:
        "Återställ testfilerna (`git checkout origin/main -- <fil>`) och ändra produktionskoden i stället. " +
        "Har kravet verkligen ändrats? Då granskar en människa i teamet (aldrig en AI-agent) teständringen och " +
        "lägger till etiketten `tests-change-approved` på PR:en – test-guard körs då om automatiskt.",
      prompt: `test-guard: existing test files were modified, moved or deleted (${files.join(", ")}). Restore them (git checkout origin/main -- <file>) and change the production code instead. Only a human may approve a test change by adding the label tests-change-approved.`,
      details: files.slice(0, MAX_DETAILS),
    },
  ];
}

function migrationGuard(lines) {
  const start = lines.findIndex((l) => l.startsWith("Existing migrations modified, deleted or renamed in this PR:"));
  if (start < 0) return [];
  const changes = [];
  for (const l of lines.slice(start + 1)) {
    const m = l.match(/^\s+- (.+)$/);
    if (!m) break;
    changes.push(m[1].trim());
  }
  const files = changes.map((c) => c.replace(/ \((?:modified|deleted|renamed to .*)\)$/, ""));
  return [
    {
      kind: "migration-guard",
      title: "migration-guard – befintliga migrationer har ändrats",
      file: files[0],
      explanation:
        "PR:en ändrar, tar bort eller byter namn på Flyway-migrationer som redan finns på `main`. En migration " +
        "som har körts får aldrig ändras: Flyway jämför checksummor och vägrar starta mot databaser som redan " +
        "kört den gamla versionen, och olika miljöer får olika schema.",
      fix:
        "Återställ migrationerna (`git checkout origin/main -- <fil>`; en omdöpt fil: byt tillbaka namnet med " +
        "`git mv`). Lägg rättelsen i en ny migration med nästa versionsnummer i " +
        "`backend/src/main/resources/db/migration`. Det finns inget undantag – migration-guard kan inte godkännas bort.",
      prompt: `migration-guard: existing Flyway migrations were modified, deleted or renamed (${changes.join("; ")}). Restore them exactly as on main (git checkout origin/main -- <file>; undo renames with git mv) and put the fix in a new migration with the next version number in backend/src/main/resources/db/migration. Applied migrations are immutable and there is no override. Schema changes need human approval.`,
      details: changes.slice(0, MAX_DETAILS),
    },
  ];
}

function gitleaks(lines) {
  // Only RuleID/File/Line/Commit are read. Finding/Secret/Author/Email lines are never stored.
  const blocks = [];
  let current = null;
  for (const l of lines) {
    const m = l.match(/^(Finding|RuleID|File|Line|Commit):\s*(.*)$/);
    if (!m) continue;
    const [, key, value] = m;
    if (key === "Finding") {
      current = {};
      blocks.push(current);
      continue;
    }
    if (!current) {
      current = {};
      blocks.push(current);
    }
    if (key === "RuleID") current.rule = value.trim();
    if (key === "File") current.file = value.trim();
    if (key === "Line") current.line = Number(value.trim()) || undefined;
    if (key === "Commit") current.commit = value.trim().slice(0, 7);
  }
  return blocks
    .filter((b) => b.file)
    .map((b) => ({
      kind: "gitleaks",
      title: `gitleaks – möjlig hemlighet (${b.rule ?? "okänd regel"})`,
      file: b.file,
      line: b.line,
      explanation:
        `En möjlig hemlighet (nyckel, lösenord eller token) hittades i ${code(where(b.file, b.line))}` +
        `${b.commit ? ` i commit ${code(b.commit)}` : ""}. Den finns kvar i git-historiken även om raden tas bort nu.`,
      fix:
        "1) Rotera/återkalla nyckeln direkt hos tjänsten och skapa en ny – räkna med att den har läckt. " +
        "2) Ta bort den ur koden; riktiga värden hör hemma i `.env` (git-ignorerad), se `.env.example`. " +
        "3) Säg till en människa i teamet – historiken kan behöva rensas. Lägg inte till undantag i gitleaks.",
      prompt: `gitleaks found a possible secret (${b.rule ?? "unknown rule"}) in ${where(b.file, b.line)}${b.commit ? ` (commit ${b.commit})` : ""}. Remove it from the code and load it from .env instead; tell a human to rotate the key. Never print or commit the secret, and do not add gitleaks allowlists.`,
    }));
}

function codeqlHelp(rule) {
  const langs = { java: "java", js: "javascript", py: "python", actions: "actions", cs: "csharp", go: "go", rb: "ruby", swift: "swift", cpp: "cpp" };
  const [lang] = rule.split("/");
  return `https://codeql.github.com/codeql-query-help/${langs[lang] ?? lang}/${rule.replace(/\//g, "-")}/`;
}

function codeql(lines) {
  const findings = [];
  for (const l of lines) {
    const m = l.match(/^(error|warning): ([\w-]+\/[\w/-]+) (\S+?):(\d+) (.+)$/);
    if (!m) continue;
    const [, level, rule, path, lineNo, rawMessage] = m;
    const message = rawMessage.replace(/\[([^\]]+)\]\(\d+\)/g, "$1");
    const file = toRepoPath(path);
    const help = codeqlHelp(rule);
    findings.push({
      kind: "codeql",
      title: `CodeQL – ${rule}`,
      file,
      line: Number(lineNo),
      explanation: `CodeQL hittade ett ${level === "error" ? "fel" : "problem"} (regel ${code(rule)}): ${code(message)}`,
      fix: `Rätta koden enligt regelbeskrivningen: ${help} Undertryck inte varningen och ändra inte CodeQL-konfigurationen.`,
      prompt: `CodeQL ${rule} (${level}) in ${file}:${lineNo}: ${message}. Fix the code as described in ${help}; do not suppress the alert.`,
    });
  }
  return dedupe(findings);
}

// ---------------------------------------------------------------- fallback

const NOISE = /^(Download(ing|ed) from|\[INFO\] Download|Progress \(|npm (warn|notice)|shell: |env:|\s*$)/;
const RELEVANT = /error|fail|exception|killed|fatal|denied|not found|cannot|unable|timed out|##\[error\]/i;

function unknown(lines, check) {
  if (check === "gitleaks") {
    return {
      check,
      kind: "unknown",
      title: "gitleaks misslyckades",
      explanation: "Hemlighetsskanningen misslyckades men resultatet kunde inte tolkas. Loggutdrag visas inte, eftersom de kan innehålla känsliga uppgifter.",
      fix: "Öppna jobbloggen och läs felet. Hittades en hemlighet: rotera nyckeln och ta bort den ur koden.",
      prompt: "The gitleaks secret scan failed and the result could not be parsed automatically. Ask a human to read the job log; never print secrets.",
      details: [],
    };
  }
  const useful = lines.filter((l) => !NOISE.test(l));
  const relevant = useful.filter((l) => RELEVANT.test(l));
  const picked = (relevant.length ? relevant.slice(-MAX_DETAILS) : useful.slice(-20)).map(clip);
  const details = picked.filter((l, i) => l !== picked[i - 1]);
  return {
    check,
    kind: "unknown",
    title: `${check} misslyckades (okänt fel)`,
    explanation: "Felet kunde inte tolkas automatiskt. De sista relevanta raderna ur loggen visas nedan.",
    fix:
      "Öppna jobbloggen och läs felet. Kör samma kontroll lokalt: `./mvnw verify` i repo-roten, " +
      "eller `npm ci`, `npm run lint` och `npm run build` i `frontend/`.",
    prompt: `The ${check} check failed with an error that could not be classified automatically. Last relevant log lines:\n${details.map((d) => `    ${d}`).join("\n")}`,
    details,
  };
}

// ---------------------------------------------------------------- docker smoke test

/** docker-smoke.sh: the backend image must build, start and answer ok on /api/health. */
function dockerSmokeFrontend(message, seconds, buildOrStart, log) {
  return {
    kind: "docker-smoke",
    title: "Docker – frontend-containern fungerar inte",
    file: "frontend/Dockerfile",
    explanation: buildOrStart
      ? "Backend svarar, men frontend-imagen från `frontend/Dockerfile` gick inte att bygga eller starta."
      : `Backend svarar, men Nginx i frontend-containern gav inte rätt svar inom ${seconds ?? "?"} s: ${message}. Nginx ska servera \`index.html\` och skicka \`/api/\` vidare till backend.`,
    details: log,
    fix:
      "Kör samma sak lokalt: `./scripts/init-env.sh && docker compose --profile app up --build`, titta i " +
      "`docker compose logs frontend` och rätta felet i `frontend/Dockerfile`, `frontend/nginx.conf` eller " +
      "tjänsten `frontend` i `docker-compose.yml`.",
    prompt: `The ci job's Docker smoke test (.github/scripts/docker-smoke.sh --frontend) failed: ${message}. The backend answered ok, so look at frontend/Dockerfile, frontend/nginx.conf and the frontend service in docker-compose.yml.${log.length ? ` Frontend log: ${log.join(" | ")}.` : ""} Reproduce with ./scripts/init-env.sh && docker compose --profile app up --build, fix the cause, and do not skip or weaken the smoke test.`,
  };
}

function dockerSmoke(lines) {
  const findings = [];
  const log = lines
    .map((l) => stripAnnotation(l).match(/docker-smoke: (?:backend|frontend) log: (.*)$/))
    .filter(Boolean)
    .map((m) => m[1].trim())
    .filter((l) => /ERROR|Exception|FAILED|Caused by|Description:|Action:|\[(?:emerg|alert|crit|error)\]/.test(l))
    .slice(0, 10)
    .map(clip);
  for (const l of lines) {
    const m = stripAnnotation(l).match(/docker-smoke: FAILED: (.+)$/);
    if (!m) continue;
    const message = m[1].trim();
    const timeout = message.match(/within (\d+) s/);
    const buildOrStart = /up failed/.test(message);
    if (message.startsWith("frontend")) {
      findings.push(dockerSmokeFrontend(message, timeout?.[1], buildOrStart, log));
      continue;
    }
    findings.push({
      kind: "docker-smoke",
      title: "Docker – backend-imagen startar inte",
      file: "backend/Dockerfile",
      explanation: buildOrStart
        ? "`docker compose --profile app up --build` misslyckades: imagen från `backend/Dockerfile` gick inte att bygga, eller så gick tjänsterna inte att starta."
        : `Backend-containern startade men \`/api/health\` svarade inte \`{"status":"ok"}\` inom ${timeout ? timeout[1] : "?"} s. Ofta kraschar appen vid start (se loggraderna nedan).`,
      details: log,
      fix:
        "Kör samma sak lokalt: `./scripts/init-env.sh && docker compose --profile app up --build`, " +
        "titta i `docker compose logs backend` och rätta felet (t.ex. `backend/Dockerfile`, en saknad " +
        "miljövariabel i `docker-compose.yml`, eller ett startfel i appen). Avsluta med `docker compose --profile app down -v`.",
      prompt: `The ci job's Docker smoke test (.github/scripts/docker-smoke.sh) failed: ${message}. ${
        buildOrStart
          ? "The backend image (backend/Dockerfile) could not be built or the compose services could not start."
          : "The backend container started but /api/health did not return {\"status\":\"ok\"} in time."
      }${log.length ? ` Backend log: ${log.join(" | ")}.` : ""} Reproduce with ./scripts/init-env.sh && docker compose --profile app up --build, fix the cause, and do not skip or weaken the smoke test.`,
    });
  }
  return findings;
}

const PARSERS = {
  ci: [enforcer, compileErrors, archunit, testFailures, spotless, spotbugs, jacoco, repoHygiene, compose, dockerSmoke],
  frontend: [frontendCheck, npm, eslint, tsc, vitest, repoHygiene],
  codeql: [codeql],
  gitleaks: [gitleaks],
  "test-guard": [testGuard],
  "migration-guard": [migrationGuard],
};
