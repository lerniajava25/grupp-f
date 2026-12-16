// The one Node API the tests use (spacing.test.ts reads the stylesheets). Declared here so the
// app's type check does not need all of @types/node; Vitest runs the tests in Node.
declare module "node:fs" {
  export function readFileSync(path: URL, encoding: "utf8"): string;
}
