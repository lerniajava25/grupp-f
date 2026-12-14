import { afterEach, describe, expect, it, vi } from "vitest";
import { analyzeImage, ApiError, findMunicipality } from "./api";

const fetchMock = vi.fn<typeof fetch>();
vi.stubGlobal("fetch", fetchMock);
afterEach(() => fetchMock.mockReset());

const signal = new AbortController().signal;
const photo = new File(["x"], "IMG_0001.jpg", { type: "image/jpeg" });

const problem = (status: number, body: object) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

async function messageOf(promise: Promise<unknown>): Promise<string> {
  const error = await promise.then(
    () => null,
    (e: unknown) => e,
  );
  expect(error).toBeInstanceOf(ApiError);
  return (error as ApiError).message;
}

describe("analyzeImage", () => {
  it("posts the file and the device's position as form fields", async () => {
    fetchMock.mockResolvedValue(Response.json({ objectKey: "k" }));
    await analyzeImage(photo, { latitude: 57.7, longitude: 11.9, accuracyMeters: 12 }, signal);

    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/images/analyze");
    expect(init?.method).toBe("POST");
    const form = init?.body as FormData;
    expect((form.get("file") as File).name).toBe("IMG_0001.jpg");
    expect(form.get("latitude")).toBe("57.7");
    expect(form.get("longitude")).toBe("11.9");
    expect(form.get("accuracyMeters")).toBe("12");
  });

  it("leaves the position out when there is none", async () => {
    fetchMock.mockResolvedValue(Response.json({ objectKey: "k" }));
    await analyzeImage(photo, null, signal);
    const form = fetchMock.mock.calls[0][1]?.body as FormData;
    expect([...form.keys()]).toEqual(["file"]);
  });

  it.each([
    [413, { title: "Bilden är för stor" }, /för stor.*10 MB/],
    [400, { title: "Ogiltig bild", reason: "UNSUPPORTED_TYPE" }, /Filtypen stöds inte/],
    [400, { title: "Ogiltig bild", reason: "CONTENT_MISMATCH" }, /Filtypen stöds inte/],
    [400, { title: "Ogiltig bild", reason: "UNREADABLE" }, /gick inte att läsa/],
    [400, { title: "Ogiltig bild", reason: "EMPTY" }, /gick inte att läsa/],
    [503, { title: "HEIC kan inte konverteras just nu" }, /HEIC/],
    [502, { title: "Bildlagringen svarar inte" }, /Något gick fel hos oss/],
    [500, { trace: "java.lang.NullPointerException" }, /Något gick fel hos oss/],
  ])("explains %i %o in Swedish without technical details", async (status, body, expected) => {
    fetchMock.mockResolvedValue(problem(status, { ...body, detail: "secret detail" }));
    const message = await messageOf(analyzeImage(photo, null, signal));
    expect(message).toMatch(expected);
    expect(message).not.toMatch(/secret|java|\{/);
  });

  it("does not need a JSON body: Nginx answers with HTML", async () => {
    const html = (status: number) => new Response("<html>nginx</html>", { status });
    fetchMock.mockResolvedValueOnce(html(413)).mockResolvedValueOnce(html(503));
    expect(await messageOf(analyzeImage(photo, null, signal))).toMatch(/för stor/);
    expect(await messageOf(analyzeImage(photo, null, signal))).toMatch(/Något gick fel hos oss/);
  });

  it("explains a network error, and an answer that is not JSON", async () => {
    fetchMock.mockRejectedValueOnce(new TypeError("Failed to fetch"));
    expect(await messageOf(analyzeImage(photo, null, signal))).toMatch(/Ingen kontakt med servern/);
    fetchMock.mockResolvedValueOnce(new Response("<!doctype html>"));
    expect(await messageOf(analyzeImage(photo, null, signal))).toMatch(/Något gick fel hos oss/);
  });

  it("refuses a file above 10 MB without uploading it", async () => {
    const big = new File([new Uint8Array(10 * 1024 * 1024 + 1)], "big.jpg");
    expect(await messageOf(analyzeImage(big, null, signal))).toMatch(/för stor/);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("says which errors can go away by trying again", async () => {
    fetchMock.mockRejectedValueOnce(new TypeError("x"));
    await expect(analyzeImage(photo, null, signal)).rejects.toMatchObject({ canRetry: true });
    fetchMock.mockResolvedValueOnce(problem(413, {}));
    await expect(analyzeImage(photo, null, signal)).rejects.toMatchObject({ canRetry: false });
  });
});

describe("findMunicipality", () => {
  it("sends the position in the body, never in the URL", async () => {
    fetchMock.mockResolvedValue(Response.json({ code: "1480", name: "Göteborg" }));
    expect(await findMunicipality({ latitude: 57.7, longitude: 11.9 }, signal)).toBe("Göteborg");
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/municipalities/lookup");
    expect(init?.headers).toEqual({ "Content-Type": "application/json" });
    expect(JSON.parse(init?.body as string)).toEqual({ latitude: 57.7, longitude: 11.9 });
  });

  it("gives null when no municipality covers the position", async () => {
    fetchMock.mockResolvedValue(problem(404, { title: "Ingen kommun på platsen" }));
    expect(await findMunicipality({ latitude: 0, longitude: 0 }, signal)).toBeNull();
  });

  it("explains a 404 that does not come from the lookup, other errors and network errors", async () => {
    fetchMock.mockResolvedValueOnce(new Response("<html>", { status: 404 }));
    expect(await messageOf(findMunicipality({ latitude: 1, longitude: 1 }, signal))).toMatch(
      /Något gick fel hos oss/,
    );
    fetchMock.mockRejectedValueOnce(new TypeError("x"));
    expect(await messageOf(findMunicipality({ latitude: 1, longitude: 1 }, signal))).toMatch(
      /Ingen kontakt med servern/,
    );
  });
});
