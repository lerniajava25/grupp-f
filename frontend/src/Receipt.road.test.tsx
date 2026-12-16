import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import Receipt from "./Receipt";
import type { Case } from "./cases";

const base: Case = {
  id: "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c",
  title: "Potthål",
  category: "Gator och vägar",
  description: "Ett djupt hål i körbanan.",
  latitude: 57.67463,
  longitude: 12.35046,
  imageKey: "00000000-0000-4000-8000-000000000001",
  status: "SUBMITTED",
  createdAt: "2026-12-16T10:00:00Z",
  municipality: { code: "1401", name: "Härryda" },
};
const toTrafikverket: Case = {
  ...base,
  recipient: { name: "Trafikverket", roadOwner: "STATE", roadNumber: "40" },
};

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

describe("the receipt of a road case", () => {
  it("says that it goes to Trafikverket, with the road", () => {
    render(<Receipt initial={toTrafikverket} />);
    expect(screen.getByText("Skickas till")).toBeInTheDocument();
    expect(screen.getByText("Trafikverket (väg 40)")).toBeInTheDocument();
  });

  it("says Trafikverket, not the municipality, in the status", async () => {
    fetchMock
      .mockResolvedValueOnce(Response.json({ ...toTrafikverket, status: "DELIVERY_FAILED" }))
      .mockResolvedValueOnce(Response.json({ ...toTrafikverket, status: "SENT" }));
    render(<Receipt initial={toTrafikverket} />);

    await act(() => vi.advanceTimersByTimeAsync(5000));
    expect(screen.getByRole("status")).toHaveTextContent(
      "Mottaget. Leveransen till Trafikverket dröjer, och vi försöker igen automatiskt.",
    );
    await act(() => vi.advanceTimersByTimeAsync(5000));
    expect(screen.getByRole("status")).toHaveTextContent("Skickat till Trafikverket");
  });

  it("tells the user about a private road", () => {
    render(
      <Receipt
        initial={{
          ...base,
          status: "SENT",
          recipient: { name: "Härryda", roadOwner: "PRIVATE", roadNumber: null },
        }}
      />,
    );
    expect(screen.getByText("Härryda")).toBeInTheDocument();
    expect(
      screen.getByText(
        "Vägen sköts av en enskild väghållare, till exempel en vägförening. Vi skickar ärendet till kommunen, som kan hänvisa det vidare.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("Skickat till kommunen");
  });

  it("shows only the municipality for any other case", () => {
    render(
      <Receipt
        initial={{ ...base, recipient: { name: "Härryda", roadOwner: null, roadNumber: null } }}
      />,
    );
    expect(screen.getByText("Härryda")).toBeInTheDocument();
    expect(screen.queryByText(/Trafikverket/)).not.toBeInTheDocument();
    expect(screen.queryByText(/enskild väghållare/)).not.toBeInTheDocument();
  });
});
