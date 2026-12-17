import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { analyzeImage, ApiError, ImageRejectedError, REJECTED, suggestAgain, TOO_MANY } from "./api";

const KEY = "00000000-0000-4000-8000-000000000001";
const signal = new AbortController().signal;
const suggestion = {
  title: "Klotter på elskåp",
  description: "Klotter på ett grått elskåp.",
  category: "Klotter och skadegörelse",
  isIssue: true,
};
const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
});
afterEach(() => vi.unstubAllGlobals());

const answer = (body: unknown, status = 200) =>
  fetchMock.mockResolvedValue(new Response(JSON.stringify(body), { status }));
const errorOf = (promise: Promise<unknown>) => promise.then(() => null, (e: unknown) => e);

describe("suggestAgain", () => {
  it("asks for a new suggestion for the stored image, without uploading anything", async () => {
    answer({ suggestion });

    expect(await suggestAgain(KEY, signal)).toEqual(suggestion);

    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe(`/api/images/${KEY}/suggestion`);
    expect(init?.method).toBe("POST");
    expect(init?.body).toBeUndefined();
  });

  it("gives null when the AI did not answer", async () => {
    answer({ suggestion: null });
    expect(await suggestAgain(KEY, signal)).toBeNull();
  });

  it("refuses an image with a person or a licence plate", async () => {
    answer({ title: "Bilden visar en person eller en registreringsskylt", status: 422 }, 422);

    const error = await errorOf(suggestAgain(KEY, signal));

    expect(error).toBeInstanceOf(ImageRejectedError);
    expect((error as ApiError).message).toBe(
      "Bilden visar en person eller en registreringsskylt. Ta en ny bild utan dem och försök igen.",
    );
    expect((error as ApiError).canRetry).toBe(false);
  });

  it("passes on the rate limit", async () => {
    answer({ title: "För många försök, vänta en stund", status: 429 }, 429);

    const error = await errorOf(suggestAgain(KEY, signal));

    expect(error).toBeInstanceOf(ApiError);
    expect(error).not.toBeInstanceOf(ImageRejectedError);
    expect((error as ApiError).message).toBe(TOO_MANY);
  });
});

describe("analyzeImage", () => {
  it("refuses an image with a person or a licence plate (422)", async () => {
    answer({ title: "Bilden visar en person eller en registreringsskylt", status: 422 }, 422);
    const photo = new File(["x"], "IMG.jpg", { type: "image/jpeg" });

    const error = await errorOf(analyzeImage(photo, null, signal));

    expect(error).toBeInstanceOf(ImageRejectedError);
    expect((error as ApiError).message).toBe(REJECTED);
  });
});
