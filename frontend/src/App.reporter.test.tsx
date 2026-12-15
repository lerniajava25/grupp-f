import { fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import App from "./App";
import type { Position } from "./api";

vi.mock("./PinMap", () => ({
  default: ({ onChange }: { onChange: (position: Position) => void }) => (
    <button type="button" onClick={() => onChange({ latitude: 59.3, longitude: 18.1 })}>
      karta
    </button>
  ),
}));

const id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
const analysis = {
  objectKey: "00000000-0000-4000-8000-000000000001",
  capturedAt: null,
  location: { source: "EXIF", latitude: 57.7066, longitude: 11.9668, accuracyMeters: null },
  suggestion: {
    title: "Trasig gatlykta",
    description: "Gatlyktan lyser inte.",
    category: "Gatubelysning",
    isIssue: true,
  },
};
const stored = (status: string) => ({
  id,
  status,
  createdAt: "2026-12-05T22:25:20.191077Z",
  municipality: { code: "1480", name: "Göteborg" },
});
const fetchMock = vi.fn<typeof fetch>(async (url) => {
  if (url === "/api/images/analyze") return Response.json(analysis);
  if (url === "/api/municipalities/lookup") return Response.json({ code: "1480", name: "Göteborg" });
  if (url === "/api/cases") return Response.json(stored("DRAFT"), { status: 201 });
  if (url === `/api/cases/${id}/verification`) return new Response(null, { status: 202 });
  return Response.json(stored("SUBMITTED"));
});
const requests = (url: string) => fetchMock.mock.calls.filter(([called]) => called === url);

beforeEach(() => {
  fetchMock.mockClear();
  vi.stubGlobal("fetch", fetchMock);
  Object.assign(URL, { createObjectURL: () => "blob:photo", revokeObjectURL: vi.fn() });
});
afterEach(() => vi.unstubAllGlobals());

const profile = {
  firstName: "Anna",
  lastName: "Andersson",
  email: "anna.andersson@example.se",
  phone: "070-123 45 67",
  address: "Storgatan 1",
};

function choose() {
  fireEvent.change(screen.getByLabelText("Välj bild"), {
    target: { files: [new File(["x"], "IMG_0001.jpg", { type: "image/jpeg" })] },
  });
}
const recipient = () => screen.getByRole("group", { name: "Skickas till" });

it("asks who reports, with a section of its own", () => {
  render(<App />);
  const section = screen.getByRole("group", { name: "Dina uppgifter" });

  expect(within(section).getByLabelText("Förnamn")).toHaveValue("");
  expect(within(section).getByLabelText("E-post")).toHaveValue("");
});

it("fills the fields from a profile, as login will", () => {
  render(<App reporter={profile} />);

  expect(screen.getByLabelText("Förnamn")).toHaveValue("Anna");
  expect(screen.getByLabelText("E-post")).toHaveValue("anna.andersson@example.se");
  expect(screen.getByLabelText("Telefon (valfritt)")).toHaveValue("070-123 45 67");
});

it("sends the reporter as typed on the page and asks for the code", async () => {
  render(<App reporter={profile} />);
  choose();
  await within(recipient()).findByText("Göteborg");
  fireEvent.change(screen.getByLabelText("Adress (valfritt)"), { target: { value: "" } });
  fireEvent.click(screen.getByRole("button", { name: "Skicka" }));

  await screen.findByLabelText("Kod från mejlet");
  expect(JSON.parse(requests("/api/cases")[0][1]?.body as string).reporter).toEqual({
    firstName: "Anna",
    lastName: "Andersson",
    email: "anna.andersson@example.se",
    phone: "070-123 45 67",
    address: null,
  });
  expect(requests(`/api/cases/${id}/verification`)).toHaveLength(1);
});

it("keeps the reporter for the next report", async () => {
  render(<App />);
  fireEvent.change(screen.getByLabelText("Förnamn"), { target: { value: "Eva" } });
  choose();
  await within(recipient()).findByText("Göteborg");
  fireEvent.click(screen.getByText("Skapa en ny felanmälan"));

  expect(screen.getByLabelText("Förnamn")).toHaveValue("Eva");
  expect(screen.getByLabelText("Rubrik")).toHaveValue("");
});
