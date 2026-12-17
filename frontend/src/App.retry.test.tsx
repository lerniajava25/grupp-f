import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "./App";

vi.mock("./PinMap", () => ({ default: () => null }));

const KEY = "00000000-0000-4000-8000-000000000001";
const REJECTED =
  "Bilden visar en person eller en registreringsskylt. Ta en ny bild utan dem och försök igen.";
const first = {
  title: "Trasig gatlykta",
  description: "Gatlyktan lyser inte.",
  category: "Gatubelysning",
  isIssue: true,
};
const second = {
  title: "Klotter på elskåp",
  description: "Klotter på ett grått elskåp.",
  category: "Klotter och skadegörelse",
  isIssue: true,
};
const analysis = (suggestion: object | null) => ({
  objectKey: KEY,
  contentType: "image/jpeg",
  size: 1,
  latitude: 57.7066,
  longitude: 11.9668,
  capturedAt: "2026-11-20T14:30:15",
  orientation: 1,
  location: { source: "EXIF", latitude: 57.7066, longitude: 11.9668, accuracyMeters: null },
  suggestion,
});

type Answer = () => Promise<Response>;
const json =
  (body: object, status = 200): Answer =>
  async () =>
    new Response(JSON.stringify(body), { status });
const rejected = json({ title: "Bilden visar en person eller en registreringsskylt", status: 422 }, 422);

let analyze: Answer;
let retry: Answer;
const fetchMock = vi.fn<typeof fetch>((url) => {
  if (url === "/api/images/analyze") return analyze();
  if (url === `/api/images/${KEY}/suggestion`) return retry();
  return json({ code: "1480", name: "Göteborg" })();
});

beforeEach(() => {
  analyze = json(analysis(first));
  retry = json({ suggestion: second });
  fetchMock.mockClear();
  vi.stubGlobal("fetch", fetchMock);
  Object.assign(URL, { createObjectURL: () => "blob:photo", revokeObjectURL: vi.fn() });
});
afterEach(() => vi.unstubAllGlobals());

const photo = new File(["x"], "IMG_0001.jpg", { type: "image/jpeg" });
function choose() {
  fireEvent.change(screen.getByLabelText("Välj bild"), { target: { files: [photo] } });
}
const retries = () => fetchMock.mock.calls.filter(([url]) => url === `/api/images/${KEY}/suggestion`);
const field = (label: string) => screen.getByLabelText(label) as HTMLInputElement;

describe("Kör AI igen", () => {
  it("is offered after an analysis with a suggestion, and replaces only category, title and description", async () => {
    render(<App />);
    choose();
    await screen.findByDisplayValue("Trasig gatlykta");
    fireEvent.change(field("Förnamn"), { target: { value: "Anna" } });
    const when = field("När").value;

    fireEvent.click(screen.getByRole("button", { name: "Kör AI igen" }));

    expect(await screen.findByDisplayValue("Klotter på elskåp")).toBeInTheDocument();
    expect(retries()).toHaveLength(1);
    expect(field("Beskrivning").value).toBe("Klotter på ett grått elskåp.");
    expect(field("Kategori").value).toBe("Klotter och skadegörelse");
    expect(field("När").value).toBe(when);
    expect(field("Förnamn").value).toBe("Anna");
    expect(screen.getByText("57.70660, 11.96680")).toBeInTheDocument();
    expect(fetchMock.mock.calls.filter(([url]) => url === "/api/images/analyze")).toHaveLength(1);
  });

  it("is offered when the AI did not answer", async () => {
    analyze = json(analysis(null));
    render(<App />);
    choose();

    expect(await screen.findByText("AI:n svarade inte.")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Kör AI igen" }));

    expect(await screen.findByDisplayValue("Klotter på elskåp")).toBeInTheDocument();
    expect(screen.queryByText("AI:n svarade inte.")).not.toBeInTheDocument();
  });

  it("shows a spinner and locks the fields while the AI runs again", async () => {
    let done: (response: Response) => void = () => {};
    retry = () => new Promise((resolve) => (done = resolve));
    render(<App />);
    choose();
    await screen.findByDisplayValue("Trasig gatlykta");

    fireEvent.click(screen.getByRole("button", { name: "Kör AI igen" }));

    expect(await screen.findByText(/AI:n tittar på bilden/)).toBeInTheDocument();
    expect(field("Rubrik")).toBeDisabled();
    expect(screen.getByRole("button", { name: "Kör AI igen" })).toBeDisabled();

    await act(async () => done(Response.json({ suggestion: second })));
    expect(screen.queryByText(/AI:n tittar på bilden/)).not.toBeInTheDocument();
    expect(field("Rubrik")).toBeEnabled();
  });

  it("keeps what the user wrote when the AI does not answer again", async () => {
    retry = json({ suggestion: null });
    render(<App />);
    choose();
    await screen.findByDisplayValue("Trasig gatlykta");
    fireEvent.change(field("Rubrik"), { target: { value: "Min rubrik" } });

    fireEvent.click(screen.getByRole("button", { name: "Kör AI igen" }));

    expect(await screen.findByText("AI:n svarade inte.")).toBeInTheDocument();
    expect(field("Rubrik").value).toBe("Min rubrik");
    expect(screen.getByRole("button", { name: "Kör AI igen" })).toBeEnabled();
  });

  it("shows the message and keeps everything when the retry fails (e.g. the rate limit)", async () => {
    retry = json({ title: "För många försök, vänta en stund", status: 429 }, 429);
    render(<App />);
    choose();
    await screen.findByDisplayValue("Trasig gatlykta");

    fireEvent.click(screen.getByRole("button", { name: "Kör AI igen" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("För många försök, vänta en stund");
    expect(field("Rubrik").value).toBe("Trasig gatlykta");
    expect(screen.getByAltText("Förhandsvisning")).toBeInTheDocument();
  });
});

describe("an image with a person or a licence plate", () => {
  it("is refused at upload: the message, no preview, and a new image can be chosen", async () => {
    analyze = rejected;
    render(<App />);
    choose();

    expect(await screen.findByRole("alert")).toHaveTextContent(REJECTED);
    expect(screen.queryByAltText("Förhandsvisning")).not.toBeInTheDocument();
    expect(screen.queryByText("Försök igen")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Kör AI igen" })).not.toBeInTheDocument();

    analyze = json(analysis(first));
    choose();
    expect(await screen.findByDisplayValue("Trasig gatlykta")).toBeInTheDocument();
    expect(screen.queryByText(REJECTED)).not.toBeInTheDocument();
  });

  it("is refused on Kör AI igen: the image and the AI's text are gone", async () => {
    retry = rejected;
    render(<App />);
    choose();
    await screen.findByDisplayValue("Trasig gatlykta");

    fireEvent.click(screen.getByRole("button", { name: "Kör AI igen" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(REJECTED);
    expect(screen.queryByAltText("Förhandsvisning")).not.toBeInTheDocument();
    expect(screen.queryByDisplayValue("Trasig gatlykta")).not.toBeInTheDocument();
    await waitFor(() =>
      expect(screen.queryByRole("button", { name: "Kör AI igen" })).not.toBeInTheDocument(),
    );
  });
});
