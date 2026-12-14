import { expect, it } from "vitest";
import { formatDateTime } from "./format";

it("formats the camera's local time in Swedish, the same in every time zone", () => {
  expect(formatDateTime("2026-11-20T14:30:15")).toBe("fredag 20 november 2026 kl. 14:30");
  expect(formatDateTime("2026-07-01T00:05")).toBe("onsdag 1 juli 2026 kl. 00:05");
});

it("gives nothing for a missing or incomplete time", () => {
  expect(formatDateTime("")).toBe("");
  expect(formatDateTime("not a date")).toBe("");
});
