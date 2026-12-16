import { afterEach, describe, expect, it, vi } from "vitest";
import { findRecipient } from "./api";

const fetchMock = vi.fn<typeof fetch>();
vi.stubGlobal("fetch", fetchMock);
afterEach(() => fetchMock.mockReset());

const signal = new AbortController().signal;
const position = { latitude: 57.71681, longitude: 11.99719 };

describe("findRecipient", () => {
  it("sends the position and the category in the body, never in the URL", async () => {
    fetchMock.mockResolvedValue(
      Response.json({ name: "Trafikverket", roadOwner: "STATE", roadNumber: "E20" }),
    );

    expect(await findRecipient(position, "Gator och vägar", signal)).toEqual({
      name: "Trafikverket",
      roadOwner: "STATE",
      roadNumber: "E20",
    });
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/recipients/lookup");
    expect(init?.method).toBe("POST");
    expect(init?.headers).toEqual({ "Content-Type": "application/json" });
    expect(JSON.parse(init?.body as string)).toEqual({ ...position, category: "Gator och vägar" });
  });

  it("gives null for anything else, so the municipality is shown as before", async () => {
    fetchMock
      .mockResolvedValueOnce(Response.json({ title: "Ingen kommun på platsen" }, { status: 404 }))
      .mockResolvedValueOnce(new Response("<html>", { status: 502 }))
      .mockResolvedValueOnce(Response.json({ id: "a case, not a recipient" }))
      .mockRejectedValueOnce(new TypeError("Failed to fetch"));

    for (let i = 0; i < 4; i++) {
      expect(await findRecipient(position, "Gator och vägar", signal)).toBeNull();
    }
  });
});
