import { afterEach, expect, it, vi } from "vitest";
import { analyzeImage, ApiError } from "./api";

const fetchMock = vi.fn<typeof fetch>();
vi.stubGlobal("fetch", fetchMock);
afterEach(() => fetchMock.mockReset());

const photo = new File(["x"], "IMG_0001.jpg", { type: "image/jpeg" });

it("shows the rate limit's Swedish title, and that trying again later can help", async () => {
  fetchMock.mockResolvedValue(
    new Response(
      JSON.stringify({
        title: "För många försök, vänta en stund",
        status: 429,
        detail: "secret detail",
      }),
      { status: 429, headers: { "Content-Type": "application/problem+json", "Retry-After": "42" } },
    ),
  );
  const error = await analyzeImage(photo, null, new AbortController().signal).catch(
    (e: unknown) => e,
  );
  expect(error).toBeInstanceOf(ApiError);
  expect((error as ApiError).message).toBe("För många försök, vänta en stund");
  expect((error as ApiError).canRetry).toBe(true);
});

it("explains a 429 without a title, e.g. from a proxy", async () => {
  fetchMock.mockResolvedValue(new Response("<html>429</html>", { status: 429 }));
  const error = await analyzeImage(photo, null, new AbortController().signal).catch(
    (e: unknown) => e,
  );
  expect((error as ApiError).message).toBe("För många försök, vänta en stund");
});
