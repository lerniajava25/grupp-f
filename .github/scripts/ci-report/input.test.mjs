// Values from the workflow_run event file are untrusted: validate before using them in API URLs.
import { test } from "node:test";
import assert from "node:assert/strict";
import { toPrNumber, toCommitSha } from "./input.mjs";

test("toPrNumber accepts positive integers (number or digit string)", () => {
  assert.equal(toPrNumber(42), 42);
  assert.equal(toPrNumber("17"), 17);
});

test("toPrNumber rejects anything that is not a positive integer", () => {
  for (const bad of [0, -1, 1.5, "42abc", "1e3", " 7", "../../orgs/x", "", null, undefined, NaN, Infinity, 2 ** 60, {}]) {
    assert.throws(() => toPrNumber(bad), /PR number/, `should reject ${String(bad)}`);
  }
});

test("toCommitSha accepts exactly 40 lowercase hex characters", () => {
  const sha = "65884adf0e2d1c3b4a59687706f5e4d3c2b1a090";
  assert.equal(toCommitSha(sha), sha);
});

test("toCommitSha rejects anything else", () => {
  for (const bad of ["65884ad", "../commits/x", "Z".repeat(40), `${"a".repeat(40)}/x`, null, 123]) {
    assert.throws(() => toCommitSha(bad), /commit SHA/, `should reject ${String(bad)}`);
  }
});
