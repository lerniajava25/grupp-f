import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "./api";
import { CaseError, createCase, FINAL_STATUSES, getCase, statusText, submitCase } from "./cases";
import type { CaseDraft } from "./cases";

const fetchMock = vi.fn<typeof fetch>();
vi.stubGlobal("fetch", fetchMock);
afterEach(() => fetchMock.mockReset());

const draft: CaseDraft = {
  title: "Trasig gatlykta",
  category: "Gatubelysning",
  description: "Lyktan lyser inte.",
  latitude: 57.7066,
  longitude: 11.9668,
  imageKey: "00000000-0000-4000-8000-000000000001",
  reporter: {
    firstName: "Anna",
    lastName: "Andersson",
    email: "anna.andersson@example.se",
    phone: "070-123 45 67",
    address: "Storgatan 1",
  },
};
const id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
const stored = {
  ...draft,
  id,
  status: "DRAFT",
  createdAt: "2026-12-05T22:25:20.191077Z",
  municipality: { code: "1480", name: "Göteborg" },
};

const problem = (status: number, body: object) =>
  new Response(JSON.stringify({ status, detail: "secret detail", ...body }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

async function errorOf(promise: Promise<unknown>): Promise<CaseError> {
  const error = await promise.then(
    () => null,
    (e: unknown) => e,
  );
  expect(error).toBeInstanceOf(CaseError);
  expect(error).toBeInstanceOf(ApiError);
  return error as CaseError;
}

describe("createCase", () => {
  it("posts exactly the documented fields as JSON", async () => {
    fetchMock.mockResolvedValue(Response.json(stored, { status: 201 }));
    expect(await createCase(draft)).toEqual(stored);

    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/cases");
    expect(init?.method).toBe("POST");
    expect(init?.headers).toEqual({ "Content-Type": "application/json" });
    expect(JSON.parse(init?.body as string)).toEqual(draft);
  });

  it("names every invalid field in Swedish", async () => {
    fetchMock.mockResolvedValue(
      problem(400, {
        title: "Ogiltigt ärende",
        fields: ["category", "description", "imageKey", "title"],
      }),
    );
    const error = await errorOf(createCase(draft));
    expect(error.fields).toEqual([
      expect.stringMatching(/^Kategori: /),
      expect.stringMatching(/^Beskrivning: .*1000 tecken/),
      expect.stringMatching(/^Bild: /),
      expect.stringMatching(/^Rubrik: .*100 tecken/),
    ]);
    expect(error.message).toBe("Ogiltigt ärende");
    expect(error.canRetry).toBe(false);
  });

  it("names a position that is out of range once", async () => {
    fetchMock.mockResolvedValue(problem(400, { title: "Ogiltigt ärende", fields: ["latitude"] }));
    expect((await errorOf(createCase(draft))).fields).toEqual([
      expect.stringMatching(/^Plats: /),
    ]);
  });

  it("explains a position in no municipality", async () => {
    fetchMock.mockResolvedValue(
      problem(400, { title: "Ogiltigt ärende", fields: ["latitude", "longitude"] }),
    );
    const error = await errorOf(createCase(draft));
    expect(error.message).toBe(
      "Platsen ligger inte i någon svensk kommun. Välj en plats i Sverige eller i svenska kustvatten.",
    );
    expect(error.fields).toEqual([]);
  });

  it("still names the category when the position is in no municipality too", async () => {
    fetchMock.mockResolvedValue(
      problem(400, { title: "Ogiltigt ärende", fields: ["category", "latitude", "longitude"] }),
    );
    const error = await errorOf(createCase(draft));
    expect(error.message).toMatch(/ligger inte i någon svensk kommun/);
    expect(error.fields).toEqual([expect.stringMatching(/^Kategori: /)]);
  });

  it("shows the Swedish title of other problems, never the detail or the JSON", async () => {
    fetchMock.mockResolvedValue(problem(429, { title: "För många försök, vänta en stund" }));
    const error = await errorOf(createCase(draft));
    expect(error.message).toBe("För många försök, vänta en stund");
    expect(error.message).not.toMatch(/secret|\{/);
    expect(error.canRetry).toBe(true);
  });

  it("explains a 429 without a title, e.g. from a proxy", async () => {
    fetchMock.mockResolvedValue(new Response("<html>429</html>", { status: 429 }));
    const error = await errorOf(createCase(draft));
    expect(error.message).toBe("För många försök, vänta en stund");
    expect(error.canRetry).toBe(true);
  });

  it.each([
    [500, { title: "Internal Server Error", trace: "java.lang.NullPointerException" }],
    [502, { title: "Bad Gateway" }],
    [503, {}],
  ])("explains %i without the server's text", async (status, body) => {
    fetchMock.mockResolvedValue(problem(status, body));
    const error = await errorOf(createCase(draft));
    expect(error.message).toBe("Något gick fel hos oss. Försök igen om en stund.");
    expect(error.canRetry).toBe(true);
  });

  it("explains an answer that is not JSON and a network error", async () => {
    fetchMock.mockResolvedValueOnce(new Response("<html>nginx</html>", { status: 400 }));
    expect((await errorOf(createCase(draft))).message).toMatch(/Något gick fel hos oss/);
    fetchMock.mockRejectedValueOnce(new TypeError("Failed to fetch"));
    const offline = await errorOf(createCase(draft));
    expect(offline.message).toMatch(/Ingen kontakt med servern/);
    expect(offline.canRetry).toBe(true);
  });
});

describe("submitCase", () => {
  it("approves the case without a body", async () => {
    fetchMock.mockResolvedValue(Response.json({ ...stored, status: "SUBMITTED" }));
    expect((await submitCase(id)).status).toBe("SUBMITTED");
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe(`/api/cases/${id}/submit`);
    expect(init?.method).toBe("POST");
    expect(init?.body).toBeUndefined();
  });

  it("reads the case when an earlier press already arrived (409 that is not a draft)", async () => {
    fetchMock
      .mockResolvedValueOnce(
        problem(409, { title: "Otillåten statusändring", currentStatus: "SUBMITTED" }),
      )
      .mockResolvedValueOnce(Response.json({ ...stored, status: "SENT" }));
    expect((await submitCase(id)).status).toBe("SENT");
    expect(fetchMock.mock.calls[1][0]).toBe(`/api/cases/${id}`);
  });

  it("shows the title of a 409 for a case that is still a draft", async () => {
    fetchMock.mockResolvedValue(
      problem(409, { title: "Otillåten statusändring", currentStatus: "DRAFT" }),
    );
    expect((await errorOf(submitCase(id))).message).toBe("Otillåten statusändring");
  });
});

describe("getCase", () => {
  it("reads one case", async () => {
    fetchMock.mockResolvedValue(Response.json({ ...stored, status: "SENT" }));
    expect((await getCase(id)).status).toBe("SENT");
    expect(fetchMock.mock.calls[0][0]).toBe(`/api/cases/${id}`);
  });

  it("explains a 404 with its Swedish title", async () => {
    fetchMock.mockResolvedValue(problem(404, { title: "Ärendet finns inte" }));
    expect((await errorOf(getCase(id))).message).toBe("Ärendet finns inte");
  });
});

describe("statuses", () => {
  it.each([
    ["SUBMITTED", "Mottaget"],
    ["DELIVERY_FAILED", "Mottaget. Leveransen till kommunen dröjer, och vi försöker igen automatiskt."],
    ["SENT", "Skickat till kommunen"],
    ["NEEDS_ATTENTION", "Mottaget. Vi hanterar leveransen manuellt."],
  ] as const)("%s is shown as the text in docs/case-lifecycle.md", (status, text) => {
    expect(statusText(status)).toBe(text);
  });

  it("are final only when nothing more happens by itself", () => {
    expect([...FINAL_STATUSES].sort()).toEqual(["NEEDS_ATTENTION", "SENT"]);
  });
});
