import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "./App";

// Göteborg at a road; the recipient depends on the category in the request.
const analysis = {
  objectKey: "00000000-0000-4000-8000-000000000001",
  contentType: "image/jpeg",
  size: 1,
  latitude: 57.71681,
  longitude: 11.99719,
  capturedAt: "2026-12-16T09:30:00",
  orientation: 1,
  location: { source: "EXIF", latitude: 57.71681, longitude: 11.99719, accuracyMeters: null },
  suggestion: {
    title: "Potthål",
    description: "Ett djupt hål i körbanan.",
    category: "Gator och vägar",
    isIssue: true,
  },
};

let roadRecipient: object = { name: "Trafikverket", roadOwner: "STATE", roadNumber: "E20" };
const fetchMock = vi.fn<typeof fetch>(async (url, init) => {
  if (url === "/api/images/analyze") return Response.json(analysis);
  if (url === "/api/municipalities/lookup") return Response.json({ code: "1480", name: "Göteborg" });
  if (url === "/api/recipients/lookup") {
    const { category } = JSON.parse(init?.body as string) as { category: string };
    return Response.json(
      category === "Gator och vägar" || category === "Snö och halka"
        ? roadRecipient
        : { name: "Göteborg", roadOwner: null, roadNumber: null },
    );
  }
  return new Response(null, { status: 404 });
});
const requests = (url: string) => fetchMock.mock.calls.filter(([called]) => called === url);

beforeEach(() => {
  roadRecipient = { name: "Trafikverket", roadOwner: "STATE", roadNumber: "E20" };
  fetchMock.mockClear();
  vi.stubGlobal("fetch", fetchMock);
  Object.assign(URL, { createObjectURL: () => "blob:photo", revokeObjectURL: vi.fn() });
});
afterEach(() => vi.unstubAllGlobals());

function choose() {
  fireEvent.change(screen.getByLabelText("Välj bild"), {
    target: { files: [new File(["x"], "IMG_0001.jpg", { type: "image/jpeg" })] },
  });
}
const recipient = () => screen.getByRole("group", { name: "Skickas till" });

describe("the recipient before sending", () => {
  it("is Trafikverket with the road for a road case on a state road", async () => {
    render(<App />);
    choose();
    expect(await within(recipient()).findByText("Trafikverket (E20)")).toBeInTheDocument();
    expect(within(recipient()).getByText("Testadress")).toBeInTheDocument();
    expect(within(recipient()).queryByText("Göteborg")).not.toBeInTheDocument();
    expect(JSON.parse(requests("/api/recipients/lookup")[0][1]?.body as string)).toEqual({
      latitude: 57.71681,
      longitude: 11.99719,
      category: "Gator och vägar",
    });
  });

  it("follows the category: another category goes back to the municipality", async () => {
    render(<App />);
    choose();
    await within(recipient()).findByText("Trafikverket (E20)");

    fireEvent.change(screen.getByLabelText("Kategori"), {
      target: { value: "Parker och grönområden" },
    });
    expect(await within(recipient()).findByText("Göteborg")).toBeInTheDocument();
    expect(within(recipient()).queryByText(/Trafikverket/)).not.toBeInTheDocument();
    // Not a road category: no question to the backend.
    expect(requests("/api/recipients/lookup")).toHaveLength(1);

    fireEvent.change(screen.getByLabelText("Kategori"), { target: { value: "Snö och halka" } });
    expect(await within(recipient()).findByText("Trafikverket (E20)")).toBeInTheDocument();
  });

  it("explains a private road", async () => {
    roadRecipient = { name: "Göteborg", roadOwner: "PRIVATE", roadNumber: null };
    render(<App />);
    choose();
    expect(await within(recipient()).findByText(/enskild väghållare/)).toBeInTheDocument();
    expect(within(recipient()).getByText("Göteborg")).toBeInTheDocument();
  });

  it("shows the municipality when the recipient cannot be looked up", async () => {
    roadRecipient = { unexpected: true };
    render(<App />);
    choose();
    await waitFor(() => expect(requests("/api/recipients/lookup")).toHaveLength(1));
    expect(await within(recipient()).findByText("Göteborg")).toBeInTheDocument();
    expect(within(recipient()).queryByText(/Trafikverket/)).not.toBeInTheDocument();
  });
});
