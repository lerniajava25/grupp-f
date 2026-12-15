import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import Receipt from "./Receipt";
import type { Case, CaseStatus } from "./cases";

const id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
const submitted: Case = {
  id,
  title: "Trasig gatlykta",
  category: "Gatubelysning",
  description: "Lyktan lyser inte.",
  latitude: 57.7066,
  longitude: 11.9668,
  imageKey: "00000000-0000-4000-8000-000000000001",
  status: "SUBMITTED",
  createdAt: "2026-12-05T22:25:20.191077Z",
  municipality: { code: "1480", name: "Göteborg" },
};
const withStatus = (status: CaseStatus) => Response.json({ ...submitted, status });

const fetchMock = vi.fn<typeof fetch>();
beforeEach(() => {
  vi.useFakeTimers();
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const fiveSeconds = () => act(() => vi.advanceTimersByTimeAsync(5000));
const status = () => screen.getByRole("status");

describe("the receipt", () => {
  it("shows the case number, the municipality and the status", () => {
    render(<Receipt initial={submitted} />);
    expect(screen.getByRole("heading", { name: "Tack! Din felanmälan är mottagen" })).toBeInTheDocument();
    expect(screen.getByText(id)).toBeInTheDocument();
    expect(screen.getByText("Göteborg")).toBeInTheDocument();
    expect(status()).toHaveTextContent("Mottaget");
  });

  it("reads the status every 5 seconds until it is final", async () => {
    fetchMock
      .mockResolvedValueOnce(withStatus("SUBMITTED"))
      .mockResolvedValueOnce(withStatus("DELIVERY_FAILED"))
      .mockResolvedValueOnce(withStatus("SENT"));
    render(<Receipt initial={submitted} />);

    await act(() => vi.advanceTimersByTimeAsync(4999));
    expect(fetchMock).not.toHaveBeenCalled();
    await act(() => vi.advanceTimersByTimeAsync(1));
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock.mock.calls[0][0]).toBe(`/api/cases/${id}`);

    await fiveSeconds();
    expect(status()).toHaveTextContent(
      "Mottaget. Leveransen till kommunen dröjer, och vi försöker igen automatiskt.",
    );

    await fiveSeconds();
    expect(status()).toHaveTextContent("Skickat till kommunen");

    await fiveSeconds();
    await fiveSeconds();
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it("stops at NEEDS_ATTENTION and says that staff handle it", async () => {
    fetchMock.mockResolvedValue(withStatus("NEEDS_ATTENTION"));
    render(<Receipt initial={submitted} />);
    await fiveSeconds();
    expect(status()).toHaveTextContent("Mottaget. Vi hanterar leveransen manuellt.");
    await fiveSeconds();
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("does not read at all when the status is already final", async () => {
    render(<Receipt initial={{ ...submitted, status: "SENT" }} />);
    await fiveSeconds();
    expect(fetchMock).not.toHaveBeenCalled();
    expect(status()).toHaveTextContent("Skickat till kommunen");
  });

  it("keeps the last status and goes on reading after a network error", async () => {
    fetchMock
      .mockRejectedValueOnce(new TypeError("Failed to fetch"))
      .mockResolvedValueOnce(withStatus("SENT"));
    render(<Receipt initial={submitted} />);
    await fiveSeconds();
    expect(status()).toHaveTextContent("Mottaget");
    expect(screen.getByText(/Kunde inte hämta den senaste statusen/)).toBeInTheDocument();

    await fiveSeconds();
    expect(status()).toHaveTextContent("Skickat till kommunen");
    expect(screen.queryByText(/Kunde inte hämta den senaste statusen/)).not.toBeInTheDocument();
  });

  it("never shows the server's text", async () => {
    fetchMock.mockResolvedValue(
      new Response(JSON.stringify({ title: "Bad Gateway", detail: "upstream secret" }), {
        status: 502,
      }),
    );
    render(<Receipt initial={submitted} />);
    await fiveSeconds();
    expect(document.body).not.toHaveTextContent(/secret|Bad Gateway|\{/);
  });

  it("stops reading when it is closed", async () => {
    fetchMock.mockResolvedValue(withStatus("SUBMITTED"));
    const { unmount } = render(<Receipt initial={submitted} />);
    unmount();
    await fiveSeconds();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("does without a municipality", () => {
    render(<Receipt initial={{ ...submitted, municipality: null }} />);
    expect(screen.getByText("Okänd")).toBeInTheDocument();
  });
});
