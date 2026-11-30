import { test } from "node:test";
import assert from "node:assert/strict";
import { safe } from "./report.mjs";

test("safe() escapes backslashes so log text cannot cancel the backtick escape", () => {
  // Without escaping "\", the input \` would become \\` (escaped backslash + live backtick).
  assert.equal(safe("\\"), "\\\\");
  assert.equal(safe("a\\`b"), "a\\\\\\`b");
});

test("safe() keeps code spans verbatim", () => {
  assert.equal(safe("run `C:\\temp` now"), "run `C:\\temp` now");
});
