import { afterEach, describe, expect, it, vi } from "vitest";
import { CaseError, confirmCode, createCase, requestCode } from "./cases";
import type { CaseDraft } from "./cases";

const fetchMock = vi.fn<typeof fetch>();
vi.stubGlobal("fetch", fetchMock);
afterEach(() => fetchMock.mockReset());

const id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
const reporter = {
  firstName: "Anna",
  lastName: "Andersson",
  email: "anna.andersson@example.se",
  phone: "",
  address: "",
};
const draft: CaseDraft = {
  title: "Trasig gatlykta",
  category: "Gatubelysning",
  description: "Lyktan lyser inte.",
  latitude: 57.7066,
  longitude: 11.9668,
  imageKey: "00000000-0000-4000-8000-000000000001",
  reporter,
};
const stored = (status: string) => ({
  id,
  title: draft.title,
  category: draft.category,
  description: draft.description,
  latitude: draft.latitude,
  longitude: draft.longitude,
  imageKey: draft.imageKey,
  status,
  createdAt: "2026-12-05T22:25:20.191077Z",
  municipality: { code: "1480", name: "Göteborg" },
});
const problem = (status: number, body: object, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify({ status, detail: "secret detail", ...body }), {
    status,
    headers: { "Content-Type": "application/problem+json", ...headers },
  });

async function errorOf(promise: Promise<unknown>): Promise<CaseError> {
  const error = await promise.then(
    () => null,
    (e: unknown) => e,
  );
  expect(error).toBeInstanceOf(CaseError);
  return error as CaseError;
}

describe("createCase with a reporter", () => {
  it("sends the reporter, and a blank phone or address as missing", async () => {
    fetchMock.mockResolvedValue(Response.json(stored("DRAFT"), { status: 201 }));
    await createCase(draft);

    expect(JSON.parse(fetchMock.mock.calls[0][1]?.body as string).reporter).toEqual({
      firstName: "Anna",
      lastName: "Andersson",
      email: "anna.andersson@example.se",
      phone: null,
      address: null,
    });
  });

  it("trims the reporter's fields", async () => {
    fetchMock.mockResolvedValue(Response.json(stored("DRAFT"), { status: 201 }));
    await createCase({
      ...draft,
      reporter: { ...reporter, firstName: " Anna ", phone: " 070-123 45 67 " },
    });

    const sent = JSON.parse(fetchMock.mock.calls[0][1]?.body as string).reporter;
    expect(sent.firstName).toBe("Anna");
    expect(sent.phone).toBe("070-123 45 67");
  });

  it("names every invalid reporter field in Swedish", async () => {
    fetchMock.mockResolvedValue(
      problem(400, {
        title: "Ogiltigt ärende",
        fields: [
          "reporter.address",
          "reporter.email",
          "reporter.firstName",
          "reporter.lastName",
          "reporter.phone",
        ],
      }),
    );
    const error = await errorOf(createCase(draft));

    expect(error.fields).toEqual([
      expect.stringMatching(/^Adress: /),
      expect.stringMatching(/^E-post: /),
      expect.stringMatching(/^Förnamn: /),
      expect.stringMatching(/^Efternamn: /),
      expect.stringMatching(/^Telefon: /),
    ]);
  });
});

describe("requestCode", () => {
  it("asks for a code without a body", async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 202 }));
    await requestCode(id);

    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe(`/api/cases/${id}/verification`);
    expect(init?.method).toBe("POST");
    expect(init?.body).toBeUndefined();
  });

  it("says how long to wait after too many code mails", async () => {
    fetchMock.mockResolvedValue(
      problem(
        429,
        { title: "För många kodmejl, vänta en stund", reason: "TOO_MANY_CODE_MAILS" },
        { "Retry-After": "301" },
      ),
    );
    const error = await errorOf(requestCode(id));

    expect(error.message).toBe(
      "Du har fått tre koder på kort tid. Vänta 6 minuter och försök igen.",
    );
    expect(error.canRetry).toBe(true);
  });

  it("says one minute, not one minuter", async () => {
    fetchMock.mockResolvedValue(
      problem(429, { reason: "TOO_MANY_CODE_MAILS" }, { "Retry-After": "40" }),
    );
    expect((await errorOf(requestCode(id))).message).toMatch(/Vänta 1 minut och/);
  });

  it("explains a code mail that could not be sent", async () => {
    fetchMock.mockResolvedValue(
      problem(503, { title: "Koden kunde inte skickas", reason: "CODE_MAIL_FAILED" }),
    );
    const error = await errorOf(requestCode(id));
    expect(error.message).toBe("Koden kunde inte skickas. Försök igen om en stund.");
    expect(error.canRetry).toBe(true);
  });

  it("never shows the server's detail", async () => {
    fetchMock.mockResolvedValue(problem(500, { title: "Internal Server Error" }));
    expect((await errorOf(requestCode(id))).message).not.toMatch(/secret|Internal/);
  });
});

describe("confirmCode", () => {
  it("sends the code and returns the submitted case", async () => {
    fetchMock.mockResolvedValue(Response.json(stored("SUBMITTED")));
    expect((await confirmCode(id, "042917")).status).toBe("SUBMITTED");

    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe(`/api/cases/${id}/verification/confirm`);
    expect(init?.method).toBe("POST");
    expect(init?.headers).toEqual({ "Content-Type": "application/json" });
    expect(JSON.parse(init?.body as string)).toEqual({ code: "042917" });
  });

  it("sends the code without spaces", async () => {
    fetchMock.mockResolvedValue(Response.json(stored("SUBMITTED")));
    await confirmCode(id, " 042 917 ");
    expect(JSON.parse(fetchMock.mock.calls[0][1]?.body as string)).toEqual({ code: "042917" });
  });

  it.each([
    [
      problem(400, { title: "Fel kod", reason: "WRONG_CODE" }),
      "Fel kod. Kontrollera koden i mejlet och försök igen.",
      false,
    ],
    [
      problem(400, { title: "Koden har gått ut", reason: "CODE_EXPIRED" }),
      "Koden har gått ut. Skicka en ny kod.",
      true,
    ],
    [
      problem(429, { title: "För många felaktiga försök", reason: "TOO_MANY_ATTEMPTS" }),
      "För många felaktiga försök. Skicka en ny kod.",
      true,
    ],
    [
      problem(400, { title: "Ogiltigt ärende", fields: ["code"] }),
      "Skriv in de sex siffrorna från mejlet.",
      false,
    ],
  ])("explains %# in Swedish", async (response, message, needsNewCode) => {
    fetchMock.mockResolvedValue(response);
    const error = await errorOf(confirmCode(id, "042917"));

    expect(error.message).toBe(message);
    expect(error.needsNewCode).toBe(needsNewCode);
    expect(error.fields).toEqual([]);
  });

  it("reads the case when an earlier confirm already submitted it", async () => {
    fetchMock
      .mockResolvedValueOnce(
        problem(409, { title: "Otillåten statusändring", currentStatus: "SUBMITTED" }),
      )
      .mockResolvedValueOnce(Response.json(stored("SENT")));

    expect((await confirmCode(id, "042917")).status).toBe("SENT");
    expect(fetchMock.mock.calls[1][0]).toBe(`/api/cases/${id}`);
  });
});
