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
const stored = (status: string) => ({
  id,
  status,
  createdAt: "2026-12-05T22:25:20.191077Z",
  municipality: { code: "1480", name: "Göteborg" },
});
const analysis = {
  objectKey: "00000000-0000-4000-8000-000000000001",
  capturedAt: null,
  location: { source: "EXIF", latitude: 57.7066, longitude: 11.9668, accuracyMeters: null },
  suggestion: {
    title: "Trasig gatlykta",
    description: "Lyktan lyser inte.",
    category: "Gatubelysning",
    isIssue: true,
  },
};

beforeEach(() => {
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>(async (url) => {
      if (url === "/api/images/analyze") return Response.json(analysis);
      if (url === "/api/municipalities/lookup") {
        return Response.json({ code: "1480", name: "Göteborg" });
      }
      if (url === "/api/cases") return Response.json(stored("DRAFT"), { status: 201 });
      if (url === `/api/cases/${id}/verification`) return new Response(null, { status: 202 });
      return Response.json(stored("SUBMITTED"));
    }),
  );
  Object.assign(URL, { createObjectURL: () => "blob:photo", revokeObjectURL: vi.fn() });
});
afterEach(() => vi.unstubAllGlobals());

const profile = {
  firstName: "Anna",
  lastName: "Andersson",
  email: "anna.andersson@example.se",
  phone: "",
  address: "",
};
const newReport = () => screen.getByRole("button", { name: "Skapa en ny felanmälan" });

async function chooseAnImage() {
  fireEvent.change(screen.getByLabelText("Välj bild"), {
    target: { files: [new File(["x"], "IMG_0001.jpg", { type: "image/jpeg" })] },
  });
  await within(screen.getByRole("group", { name: "Skickas till" })).findByText("Göteborg");
}

it("sets Skapa en ny felanmälan apart in the form", async () => {
  render(<App reporter={profile} />);
  await chooseAnImage();

  expect(newReport()).toHaveClass("button", "new-report");
});

it("sets Skapa en ny felanmälan apart on the receipt", async () => {
  render(<App reporter={profile} />);
  await chooseAnImage();
  fireEvent.click(screen.getByRole("button", { name: "Skicka" }));
  fireEvent.change(await screen.findByLabelText("Kod från mejlet"), {
    target: { value: "042917" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Bekräfta och skicka" }));
  await screen.findByText(id);

  expect(newReport()).toHaveClass("button", "new-report");
});
