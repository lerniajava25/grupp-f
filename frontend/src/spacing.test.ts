// The spacing rules of the stylesheets. Vitest does not apply CSS (css: false in
// vitest.config.ts), so the rules themselves are checked here; how they look at 375 px and on a
// desktop was checked in a browser (PR description).
import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

// Read from disk: with css: false, Vitest also empties "?raw" CSS imports.
const css = (file: string) => readFileSync(new URL(file, import.meta.url), "utf8");
const index = css("./index.css");
const app = css("./App.css");

/** The declarations of the first rule whose selector list is exactly {@code selector}. */
function rule(source: string, selector: string): string {
  const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const match = new RegExp(`(?:^|\\n)${escaped}\\s*\\{([^}]*)\\}`).exec(source);
  expect(match, `a rule for ${selector}`).not.toBeNull();
  return match![1];
}

describe("the spacing scale", () => {
  it("is a set of variables, from the sizes the cards already use", () => {
    const root = rule(index, ":root");
    expect(root).toContain("--space-xs: 0.375rem;");
    expect(root).toContain("--space-s: 0.5rem;");
    expect(root).toContain("--space-m: 0.75rem;");
    expect(root).toContain("--space-l: 1rem;");
    expect(root).toContain("--space-xl: 1.25rem;");
    expect(root).toContain("--space-2xl: 2rem;");
  });
});

describe("button stacks", () => {
  it("keep a clear gap between their buttons", () => {
    const actions = rule(app, ".actions");
    expect(actions).toContain("display: grid;");
    expect(actions).toContain("gap: var(--space-m);");
  });

  it("stand clear of the field above them", () => {
    expect(rule(app, ".actions")).toContain("margin-top: var(--space-xl);");
  });
});

describe("Skapa en ny felanmälan", () => {
  it("is set apart from what comes before it, as a separate action", () => {
    expect(rule(app, ".new-report")).toContain("margin-top: var(--space-2xl);");
  });

  it("is set apart as far in the form, where the grid already adds a gap", () => {
    // The form's grid gap is 1rem (--space-l): with it, the same 2rem as on the receipt page.
    expect(rule(app, "form > .new-report")).toContain("margin-top: var(--space-l);");
  });
});

describe("the receipt", () => {
  it("has space between its heading and the case details", () => {
    expect(rule(app, ".receipt h1")).toContain("margin: 0 0 var(--space-l);");
  });
});
