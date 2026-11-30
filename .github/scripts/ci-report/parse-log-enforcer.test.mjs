// maven-enforcer-plugin failures (wrong JDK or Maven version), from real build output.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parseJobLog } from "./parse-log.mjs";

const fixture = (name) =>
  readFileSync(new URL(`./fixtures/${name}`, import.meta.url), "utf8");

function assertWellFormed(finding) {
  for (const key of ["check", "kind", "title", "explanation", "fix", "prompt"]) {
    assert.ok(typeof finding[key] === "string" && finding[key].length > 0, `${key} must be a non-empty string`);
  }
}

test("enforcer: wrong JDK is explained with the detected version and how to pick JDK 25", () => {
  const findings = parseJobLog("ci", fixture("enforcer-java.txt"));
  assert.deepEqual(findings.map((f) => f.kind), ["enforcer-java"]);
  const [f] = findings;
  assertWellFormed(f);
  assert.equal(f.check, "ci");
  assert.equal(f.file, "pom.xml");
  assert.match(f.title, /Java 25/);
  assert.match(f.explanation, /21/);
  assert.match(f.explanation, /Java 25 krävs/);
  assert.match(f.fix, /File → Project Structure → SDK → Download JDK/);
  assert.match(f.fix, /JAVA_HOME/);
  assert.match(f.fix, /sänk inte/i);
  assert.match(f.prompt, /JDK 25/);
});

test("enforcer: wrong Maven version says to use the Maven wrapper", () => {
  const findings = parseJobLog("ci", fixture("enforcer-maven.txt"));
  assert.deepEqual(findings.map((f) => f.kind), ["enforcer-maven"]);
  const [f] = findings;
  assertWellFormed(f);
  assert.equal(f.file, "pom.xml");
  assert.match(f.fix, /\.\/mvnw/);
  assert.match(f.explanation, /Maven 3\.10\.2 eller senare krävs/);
});
