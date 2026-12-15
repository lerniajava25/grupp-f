import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import App from "./App";
import type { Position } from "./api";

// The real map has its own test (PinMap.test.tsx); here a button places the pin.
vi.mock("./PinMap", () => ({
  default: ({ onChange }: { onChange: (position: Position) => void }) => (
    <button type="button" onClick={() => onChange({ latitude: 59.3, longitude: 18.1 })}>
      karta
    </button>
  ),
}));

const objectKey = "00000000-0000-4000-8000-000000000001";
const id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
const analysis = {
  objectKey,
  capturedAt: "2026-11-20T14:30:15",
  location: { source: "EXIF", latitude: 57.7066, longitude: 11.9668, accuracyMeters: null },
  suggestion: {
    title: "Trasig gatlykta",
    description: "Gatlyktan lyser inte.",
    category: "Gatubelysning",
    isIssue: true,
  },
};
const noPosition = { source: "NONE", latitude: null, longitude: null, accuracyMeters: null };
const stored = (status: string, body: Record<string, unknown>) => ({
  ...body,
  id,
  status,
  createdAt: "2026-12-05T22:25:20.191077Z",
  municipality: { code: "1480", name: "Göteborg" },
});

let analyzeBody: object;
const fetchMock = vi.fn<typeof fetch>(async (url, init) => {
  if (url === "/api/images/analyze") return Response.json(analyzeBody);
  if (url === "/api/municipalities/lookup") return Response.json({ code: "1480", name: "Göteborg" });
  if (url === "/api/cases") {
    return Response.json(stored("DRAFT", JSON.parse(init?.body as string)), { status: 201 });
  }
  return Response.json(stored("SUBMITTED", {}));
});
const requests = (url: string) => fetchMock.mock.calls.filter(([called]) => called === url);

beforeEach(() => {
  analyzeBody = analysis;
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
const send = () => screen.getByRole("button", { name: "Skicka" });

function fillInTheReporter() {
  fireEvent.change(screen.getByLabelText("Förnamn"), { target: { value: "Anna" } });
  fireEvent.change(screen.getByLabelText("Efternamn"), { target: { value: "Andersson" } });
  fireEvent.change(screen.getByLabelText("E-post"), {
    target: { value: "anna.andersson@example.se" },
  });
}

/** Types the code from the mail and confirms it. */
async function confirmTheCode() {
  fireEvent.change(await screen.findByLabelText("Kod från mejlet"), {
    target: { value: "042917" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Bekräfta och skicka" }));
}
const recipient = () => screen.getByRole("group", { name: "Skickas till" });

it("sends the fields as they are on the page and shows the receipt", async () => {
  render(<App />);
  choose();
  await within(recipient()).findByText("Göteborg");
  fireEvent.change(screen.getByLabelText("Rubrik"), { target: { value: "Min rubrik" } });
  fillInTheReporter();
  fireEvent.click(send());
  await confirmTheCode();

  expect(
    await screen.findByRole("heading", { name: "Tack! Din felanmälan är mottagen" }),
  ).toBeInTheDocument();
  expect(JSON.parse(requests("/api/cases")[0][1]?.body as string)).toEqual({
    title: "Min rubrik",
    category: "Gatubelysning",
    description: "Gatlyktan lyser inte.",
    latitude: 57.7066,
    longitude: 11.9668,
    imageKey: objectKey,
    reporter: {
      firstName: "Anna",
      lastName: "Andersson",
      email: "anna.andersson@example.se",
      phone: null,
      address: null,
    },
  });
  expect(requests(`/api/cases/${id}/verification`)).toHaveLength(1);
  expect(requests(`/api/cases/${id}/verification/confirm`)).toHaveLength(1);
  expect(screen.getByText(id)).toBeInTheDocument();
  expect(screen.getByRole("status")).toHaveTextContent("Mottaget");
  expect(screen.queryByLabelText("Rubrik")).not.toBeInTheDocument();
});

it("starts over from the receipt", async () => {
  render(<App />);
  choose();
  await within(recipient()).findByText("Göteborg");
  fillInTheReporter();
  fireEvent.click(send());
  await confirmTheCode();
  await screen.findByText(id);
  fireEvent.click(screen.getByText("Skapa en ny felanmälan"));

  expect(screen.queryByText(id)).not.toBeInTheDocument();
  expect(screen.getByLabelText("Rubrik")).toHaveValue("");
});

it("cannot send before a place is chosen", async () => {
  analyzeBody = { ...analysis, location: noPosition };
  render(<App />);
  choose();
  await screen.findByText(/Vi vet inte var bilden är tagen/);
  expect(send()).toBeDisabled();

  fireEvent.click(screen.getByText("karta"));
  await within(recipient()).findByText("Göteborg");
  await waitFor(() => expect(send()).toBeEnabled());
});

it("says that the case goes to a test mailbox, not to the municipality", async () => {
  render(<App />);
  choose();
  await within(recipient()).findByText("Göteborg");
  expect(within(recipient()).getByText(/testbrevlåda/)).toBeInTheDocument();
});
