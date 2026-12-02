// Tests for repo-hygiene.sh's database rules (AGENTS.md "Database"): no H2, and Hibernate never
// creates or updates the schema (only Flyway migrations do).
import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { mkdtempSync, mkdirSync, writeFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const SCRIPT = join(dirname(fileURLToPath(import.meta.url)), "repo-hygiene.sh");

/** Escapes every RegExp metacharacter (including backslash) so a path matches literally. */
const escapeRegExp = (text) => text.replace(/[\\^$.*+?()[\]{}|]/g, "\\$&");

/** A throwaway git repo with the given tracked files; returns the script's exit code and output. */
function hygiene(t, files) {
  const dir = mkdtempSync(join(tmpdir(), "repo-hygiene-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  execFileSync("git", ["init", "-q"], { cwd: dir });
  for (const [path, content] of Object.entries(files)) {
    mkdirSync(join(dir, dirname(path)), { recursive: true });
    writeFileSync(join(dir, path), content);
  }
  execFileSync("git", ["add", "-A"], { cwd: dir });
  const r = spawnSync("bash", [SCRIPT], { cwd: dir, encoding: "utf8" });
  return { status: r.status, out: r.stdout + r.stderr };
}

const POM_WITH = (deps) => `<project>\n  <dependencies>\n${deps}  </dependencies>\n</project>\n`;
const DEP = (groupId, artifactId, scope = "test") =>
  `    <dependency>\n      <groupId>${groupId}</groupId>\n      <artifactId>${artifactId}</artifactId>\n      <scope>${scope}</scope>\n    </dependency>\n`;

test("a clean repo passes", (t) => {
  const { status, out } = hygiene(t, {
    "backend/pom.xml": POM_WITH(DEP("org.testcontainers", "postgresql")),
    "backend/src/main/resources/application.properties": "spring.jpa.hibernate.ddl-auto=validate\n",
    "backend/src/test/resources/application-test.yml": "spring:\n  jpa:\n    hibernate:\n      ddl-auto: none\n",
    "README.md": "Never use ddl-auto=update; `spring.jpa.hibernate.ddl-auto` must be validate.\n",
  });
  assert.equal(status, 0, out);
  assert.match(out, /repo-hygiene: OK/);
});

test("H2 as a Maven dependency fails, with file and line", (t) => {
  const { status, out } = hygiene(t, {
    "backend/pom.xml": POM_WITH(DEP("org.testcontainers", "postgresql") + DEP("com.h2database", "h2")),
  });
  assert.equal(status, 1, out);
  assert.match(out, /::error file=backend\/pom\.xml,line=9::repo-hygiene: H2 dependency in backend\/pom\.xml:9/);
});

test("H2 in the root pom (dependencyManagement) and in Gradle files fails too", (t) => {
  const { status, out } = hygiene(t, {
    "pom.xml": POM_WITH(DEP("com.h2database", "h2", "runtime")),
    "backend/build.gradle.kts": 'dependencies {\n    testRuntimeOnly("com.h2database:h2:2.3.232")\n}\n',
    "gradle/libs.versions.toml": '[libraries]\nh2 = { module = "com.h2database:h2", version = "2.3.232" }\n',
  });
  assert.equal(status, 1, out);
  assert.match(out, /repo-hygiene: H2 dependency in pom\.xml:4/);
  assert.match(out, /repo-hygiene: H2 dependency in backend\/build\.gradle\.kts:2/);
  assert.match(out, /repo-hygiene: H2 dependency in gradle\/libs\.versions\.toml:2/);
});

test("ddl-auto create, create-drop and update fail in properties, YAML, Java and env files", (t) => {
  const { status, out } = hygiene(t, {
    "backend/src/main/resources/application.properties": "spring.jpa.hibernate.ddl-auto=update\n",
    "backend/src/main/resources/application-dev.yml": "spring:\n  jpa:\n    hibernate:\n      ddl-auto: \"create-drop\"\n",
    "backend/src/test/java/se/kommunfix/XTest.java":
      '@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")\nclass XTest {}\n',
    "backend/src/test/java/se/kommunfix/YTest.java":
      'class YTest {\n  static void props(DynamicPropertyRegistry r) {\n    r.add("spring.jpa.hibernate.ddl-auto", () -> "update");\n  }\n}\n',
    "docker-compose.yml": "services:\n  backend:\n    environment:\n      SPRING_JPA_HIBERNATE_DDL_AUTO: update\n",
    ".env.example": "SPRING_JPA_HIBERNATE_DDL_AUTO=create\n",
  });
  assert.equal(status, 1, out);
  for (const [file, line, value] of [
    ["backend/src/main/resources/application.properties", 1, "update"],
    ["backend/src/main/resources/application-dev.yml", 4, "create-drop"],
    ["backend/src/test/java/se/kommunfix/XTest.java", 1, "create"],
    ["backend/src/test/java/se/kommunfix/YTest.java", 3, "update"],
    ["docker-compose.yml", 4, "update"],
    [".env.example", 1, "create"],
  ]) {
    const re = new RegExp(`::error file=${escapeRegExp(file)},line=${line}::repo-hygiene: forbidden ddl-auto value '${value}' in ${escapeRegExp(file)}:${line}`);
    assert.match(out, re);
  }
});

test("a placeholder default (${DDL_AUTO:update}) and the Hibernate property name are caught too", (t) => {
  const { status, out } = hygiene(t, {
    "a.properties": "spring.jpa.hibernate.ddl-auto=${DDL_AUTO:update}\n",
    "b.properties": "spring.jpa.properties.hibernate.hbm2ddl.auto=create-drop\n",
  });
  assert.equal(status, 1, out);
  assert.match(out, /forbidden ddl-auto value 'update' in a\.properties:1/);
  assert.match(out, /forbidden ddl-auto value 'create-drop' in b\.properties:1/);
});

test("validate and none pass, and values like 'updated' are not mistaken for update", (t) => {
  const { status, out } = hygiene(t, {
    "a.properties": "spring.jpa.hibernate.ddl-auto=validate\n",
    "b.yml": "spring.jpa.hibernate.ddl-auto: none\n",
    "c.properties": "spring.jpa.hibernate.ddl-auto=${DDL_AUTO:validate}\n# app.last-updated=update\n",
  });
  assert.equal(status, 0, out);
});
