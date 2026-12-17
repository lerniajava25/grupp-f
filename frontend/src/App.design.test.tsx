// The design (Claude Design): AI suggestions are marked until the user changes them, the steps
// follow the report, and the fonts are self-hosted.
import { readFileSync } from "node:fs";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "./App";
import type { Position } from "./api";

vi.mock("./PinMap", () => ({
  default: ({ onChange }: { onChange: (position: Position) => void }) => (
    <button type="button" onClick={() => onChange({ latitude: 59.3, longitude: 18.1 })}>
      karta
    </button>
  ),
}));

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
    vi.fn<typeof fetch>(async (url) =>
      url === "/api/images/analyze"
        ? Response.json(analysis)
        : Response.json({ code: "1480", name: "Göteborg" }),
    ),
  );
  Object.assign(URL, { createObjectURL: () => "blob:photo", revokeObjectURL: vi.fn() });
});
afterEach(() => vi.unstubAllGlobals());

async function chooseAnImage() {
  fireEvent.change(screen.getByLabelText("Välj bild"), {
    target: { files: [new File(["x"], "IMG_0001.jpg", { type: "image/jpeg" })] },
  });
  await within(screen.getByRole("group", { name: "Skickas till" })).findByText("Göteborg");
}

const fieldOf = (label: string) => screen.getByLabelText(label).closest(".kf-field")!;

describe("AI suggestions", () => {
  it("are marked as suggestions", async () => {
    render(<App />);
    await chooseAnImage();

    for (const label of ["Kategori", "Rubrik", "Beskrivning"]) {
      expect(within(fieldOf(label) as HTMLElement).getByText("AI-förslag")).toBeInTheDocument();
      expect(screen.getByLabelText(label)).toHaveClass("is-ai");
    }
  });

  it("are marked as changed once the user edits them", async () => {
    render(<App />);
    await chooseAnImage();

    fireEvent.change(screen.getByLabelText("Rubrik"), { target: { value: "Min rubrik" } });

    const title = fieldOf("Rubrik") as HTMLElement;
    expect(within(title).getByText("Ändrat av dig")).toBeInTheDocument();
    expect(within(title).queryByText("AI-förslag")).not.toBeInTheDocument();
    expect(screen.getByLabelText("Rubrik")).not.toHaveClass("is-ai");
  });
});

describe("the steps", () => {
  it("start at the photo", () => {
    render(<App />);

    const steps = screen.getByRole("list", { name: "Hur långt du har kommit" });
    expect(within(steps).getAllByRole("listitem")[0]).toHaveClass("is-current");
  });

  it("are all done once the image is analysed and the municipality found", async () => {
    render(<App />);
    await chooseAnImage();

    const steps = screen.getByRole("list", { name: "Hur långt du har kommit" });
    for (const step of within(steps).getAllByRole("listitem")) expect(step).toHaveClass("is-done");
  });
});

describe("fonts", () => {
  const read = (file: string) => readFileSync(new URL(file, import.meta.url), "utf8");

  it("are self-hosted: nothing is loaded from Google Fonts", () => {
    for (const file of ["../index.html", "./main.tsx", "./index.css", "./styles/kf.css"]) {
      expect(read(file)).not.toContain("fonts.googleapis.com");
      expect(read(file)).not.toContain("fonts.gstatic.com");
    }
    expect(read("./main.tsx")).toContain('import "@fontsource/inter/400.css";');
    expect(read("./main.tsx")).toContain('import "@fontsource/schibsted-grotesk/700.css";');
  });

  it("are the design's, through the tokens", () => {
    const tokens = read("./styles/tokens.css");
    expect(tokens).toContain('--kf-font-sans: "Inter"');
    expect(tokens).toContain('--kf-font-display: "Schibsted Grotesk"');
  });
});
