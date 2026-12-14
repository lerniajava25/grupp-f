import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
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

const analysis = {
  objectKey: "00000000-0000-4000-8000-000000000001",
  contentType: "image/jpeg",
  size: 1,
  latitude: 57.7066,
  longitude: 11.9668,
  capturedAt: "2026-11-20T14:30:15" as string | null,
  orientation: 1,
  location: {
    source: "EXIF",
    latitude: 57.7066 as number | null,
    longitude: 11.9668 as number | null,
    accuracyMeters: null as number | null,
  },
  suggestion: {
    title: "Trasig gatlykta",
    description: "Gatlyktan lyser inte.",
    category: "Gatubelysning",
    isIssue: true,
  } as object | null,
};
const noPosition = { source: "NONE", latitude: null, longitude: null, accuracyMeters: null };

type Answer = () => Promise<Response>;
const json =
  (body: object, status = 200): Answer =>
  async () =>
    new Response(JSON.stringify(body), { status });
const offline: Answer = async () => {
  throw new TypeError("Failed to fetch");
};

let analyze: Answer;
let lookup: Answer;
const fetchMock = vi.fn<typeof fetch>((url) =>
  url === "/api/images/analyze" ? analyze() : lookup(),
);
const getCurrentPosition = vi.fn<Geolocation["getCurrentPosition"]>();

beforeEach(() => {
  analyze = json(analysis);
  lookup = json({ code: "1480", name: "Göteborg" });
  fetchMock.mockClear();
  getCurrentPosition.mockReset();
  vi.stubGlobal("fetch", fetchMock);
  Object.assign(URL, { createObjectURL: () => "blob:photo", revokeObjectURL: vi.fn() });
  Object.defineProperty(navigator, "geolocation", {
    value: { getCurrentPosition },
    configurable: true,
  });
});
afterEach(() => {
  Reflect.deleteProperty(navigator, "geolocation");
  vi.unstubAllGlobals();
});

const photo = new File(["x"], "IMG_0001.jpg", { type: "image/jpeg" });
function choose(label = "Välj bild", file = photo) {
  fireEvent.change(screen.getByLabelText(label), { target: { files: [file] } });
}
const requests = (url: string) => fetchMock.mock.calls.filter(([called]) => called === url);
const recipient = () => screen.getByRole("group", { name: "Skickas till" });

describe("choosing an image", () => {
  it("offers the camera and the photo library, with the formats the API accepts", () => {
    render(<App />);
    const camera = screen.getByLabelText("Ta foto");
    const library = screen.getByLabelText("Välj bild");
    expect(camera).toHaveAttribute("capture", "environment");
    expect(library).not.toHaveAttribute("capture");
    for (const input of [camera, library]) {
      expect(input).toHaveAttribute("accept", "image/jpeg,image/png,image/webp,image/heic");
    }
  });

  it("sends the device's position with a new photo", async () => {
    getCurrentPosition.mockImplementation((success) =>
      success({ coords: { latitude: 59.3, longitude: 18.1, accuracy: 9 } } as GeolocationPosition),
    );
    render(<App />);
    choose("Ta foto");
    await waitFor(() => expect(requests("/api/images/analyze")).toHaveLength(1));
    const form = requests("/api/images/analyze")[0][1]?.body as FormData;
    expect(form.get("latitude")).toBe("59.3");
    expect(form.get("accuracyMeters")).toBe("9");
  });

  it("does not ask for the position when an existing image is chosen", async () => {
    render(<App />);
    choose("Välj bild");
    await screen.findByDisplayValue("Trasig gatlykta");
    expect(getCurrentPosition).not.toHaveBeenCalled();
  });

  it("accepts a HEIC even if the browser does not know its type", async () => {
    render(<App />);
    choose("Välj bild", new File(["x"], "IMG_0001.HEIC", { type: "" }));
    expect(await screen.findByDisplayValue("Trasig gatlykta")).toBeInTheDocument();
  });

  it("shows the stored JPEG when the browser cannot show the chosen file (HEIC)", async () => {
    render(<App />);
    choose();
    fireEvent.error(screen.getByAltText("Förhandsvisning"));
    expect(await screen.findByAltText("Förhandsvisning")).toHaveAttribute(
      "src",
      `/api/images/${analysis.objectKey}`,
    );
  });

  it("shows that the AI is working and locks the fields meanwhile", async () => {
    let answer: (response: Response) => void = () => {};
    analyze = () => new Promise((resolve) => (answer = resolve));
    render(<App />);
    choose();
    expect(await screen.findByText(/AI:n tittar på bilden/)).toBeInTheDocument();
    expect(screen.getByAltText("Förhandsvisning")).toHaveAttribute("src", "blob:photo");
    expect(screen.getByLabelText("Rubrik")).toBeDisabled();

    await act(async () => answer(Response.json(analysis)));
    expect(screen.queryByText(/AI:n tittar på bilden/)).not.toBeInTheDocument();
    expect(screen.getByLabelText("Rubrik")).toBeEnabled();
  });

  it("ignores the answer for an image that has been replaced", async () => {
    const answers: ((response: Response) => void)[] = [];
    analyze = () => new Promise((resolve) => answers.push(resolve));
    render(<App />);
    choose();
    await waitFor(() => expect(answers).toHaveLength(1));
    choose();
    await waitFor(() => expect(answers).toHaveLength(2));
    const second = { ...analysis, suggestion: { ...analysis.suggestion, title: "Andra bilden" } };
    await act(async () => answers[1](Response.json(second)));
    await act(async () => answers[0](Response.json(analysis)));
    expect(screen.getByLabelText("Rubrik")).toHaveValue("Andra bilden");
  });
});

describe("the fields", () => {
  it("are filled from the answer and can be edited", async () => {
    render(<App />);
    choose();
    expect(await screen.findByDisplayValue("Trasig gatlykta")).toBe(screen.getByLabelText("Rubrik"));
    expect(screen.getByLabelText("Beskrivning")).toHaveValue("Gatlyktan lyser inte.");
    expect(screen.getByLabelText("Kategori")).toHaveValue("Gatubelysning");
    expect(screen.getByLabelText("När")).toHaveValue("2026-11-20T14:30");
    expect(screen.getByText("fredag 20 november 2026 kl. 14:30")).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText("Rubrik"), { target: { value: "Min rubrik" } });
    fireEvent.change(screen.getByLabelText("Kategori"), { target: { value: "Övrigt" } });
    fireEvent.change(screen.getByLabelText("När"), { target: { value: "2026-11-21T08:00" } });
    expect(screen.getByLabelText("Rubrik")).toHaveValue("Min rubrik");
    expect(screen.getByLabelText("Kategori")).toHaveValue("Övrigt");
    expect(screen.getByText("lördag 21 november 2026 kl. 08:00")).toBeInTheDocument();
  });

  it("asks for the time when the image has none", async () => {
    analyze = json({ ...analysis, capturedAt: null });
    render(<App />);
    choose();
    expect(await screen.findByText(/Bilden saknar tid/)).toBeInTheDocument();
    expect(screen.getByLabelText("När")).toHaveValue("");
  });

  it("stay editable when the AI has no suggestion", async () => {
    analyze = json({ ...analysis, suggestion: null });
    render(<App />);
    choose();
    expect(await screen.findByText(/AI:n kunde inte ge något förslag/)).toBeInTheDocument();
    const title = screen.getByLabelText("Rubrik");
    expect(title).toBeEnabled();
    expect(title).toHaveValue("");
    fireEvent.change(title, { target: { value: "Egen" } });
    expect(title).toHaveValue("Egen");
  });

  it("say so when the image shows no problem", async () => {
    analyze = json({ ...analysis, suggestion: { ...analysis.suggestion, isIssue: false } });
    render(<App />);
    choose();
    expect(await screen.findByText(/ser inget fel på bilden/)).toBeInTheDocument();
    expect(screen.getByLabelText("Rubrik")).toBeEnabled();
  });

  it("are emptied by 'Skapa en ny felanmälan'", async () => {
    render(<App />);
    choose();
    await within(recipient()).findByText("Göteborg");
    fireEvent.click(screen.getByText("Skapa en ny felanmälan"));
    expect(screen.getByLabelText("Rubrik")).toHaveValue("");
    expect(screen.getByLabelText("När")).toHaveValue("");
    expect(screen.queryByText("Göteborg")).not.toBeInTheDocument();
    expect(screen.queryByAltText("Förhandsvisning")).not.toBeInTheDocument();
  });
});

describe("position and municipality", () => {
  it("shows the image's position and the municipality, marked as a test address", async () => {
    render(<App />);
    choose();
    expect(await within(recipient()).findByText("Göteborg")).toBeInTheDocument();
    expect(within(recipient()).getByText("Testadress")).toBeInTheDocument();
    expect(screen.getByText("Från bilden")).toBeInTheDocument();
    expect(JSON.parse(requests("/api/municipalities/lookup")[0][1]?.body as string)).toEqual({
      latitude: 57.7066,
      longitude: 11.9668,
    });
    expect(screen.queryByText("karta")).not.toBeInTheDocument();
  });

  it("shows when the position comes from the device", async () => {
    const location = { source: "DEVICE", latitude: 59.3, longitude: 18.1, accuracyMeters: 12.4 };
    analyze = json({ ...analysis, location });
    render(<App />);
    choose();
    expect(await screen.findByText("Från din enhet (± 12 m)")).toBeInTheDocument();
  });

  it("lets the user place a pin when there is no position", async () => {
    analyze = json({ ...analysis, location: noPosition });
    render(<App />);
    choose();
    expect(await screen.findByText(/Vi vet inte var bilden är tagen/)).toBeInTheDocument();
    expect(requests("/api/municipalities/lookup")).toHaveLength(0);
    fireEvent.click(screen.getByText("karta"));
    expect(await within(recipient()).findByText("Göteborg")).toBeInTheDocument();
    expect(screen.getByText("Vald på kartan")).toBeInTheDocument();
    expect(JSON.parse(requests("/api/municipalities/lookup")[0][1]?.body as string)).toEqual({
      latitude: 59.3,
      longitude: 18.1,
    });
  });

  it("lets the user correct a position", async () => {
    render(<App />);
    choose();
    fireEvent.click(await screen.findByText("Ändra på kartan"));
    lookup = json({ code: "0180", name: "Stockholm" });
    fireEvent.click(screen.getByText("karta"));
    expect(await within(recipient()).findByText("Stockholm")).toBeInTheDocument();
    expect(screen.getByText("Vald på kartan")).toBeInTheDocument();
  });

  it("says so when no municipality covers the position", async () => {
    lookup = json({ title: "Ingen kommun på platsen", status: 404 }, 404);
    render(<App />);
    choose();
    expect(await screen.findByText(/ligger inte i någon svensk kommun/)).toBeInTheDocument();
    expect(screen.getByText("karta")).toBeInTheDocument();
    expect(screen.queryByText("Testadress")).not.toBeInTheDocument();
  });

  it("can look up the municipality again after a network error", async () => {
    lookup = offline;
    render(<App />);
    choose();
    expect(await screen.findByText(/Ingen kontakt med servern/)).toBeInTheDocument();
    lookup = json({ code: "1480", name: "Göteborg" });
    fireEvent.click(screen.getByText("Försök igen"));
    expect(await within(recipient()).findByText("Göteborg")).toBeInTheDocument();
    expect(screen.queryByText(/Ingen kontakt med servern/)).not.toBeInTheDocument();
  });
});

describe("errors", () => {
  it.each([
    [413, { title: "Bilden är för stor" }, /för stor/],
    [400, { title: "Ogiltig bild", reason: "UNSUPPORTED_TYPE" }, /Filtypen stöds inte/],
    [400, { title: "Ogiltig bild", reason: "UNREADABLE" }, /gick inte att läsa/],
    [503, { title: "HEIC kan inte konverteras just nu" }, /HEIC/],
  ])("shows %i %o as an alert and keeps the fields usable", async (status, body, expected) => {
    analyze = json({ ...body, detail: "internal detail" }, status);
    render(<App />);
    choose();
    expect(await screen.findByRole("alert")).toHaveTextContent(expected);
    expect(document.body).not.toHaveTextContent("internal detail");
    expect(screen.getByLabelText("Rubrik")).toBeEnabled();
    expect(screen.queryByText("Försök igen")).not.toBeInTheDocument();
  });

  it("does not promise a preview for a file that was refused", async () => {
    analyze = json({ title: "Ogiltig bild", reason: "UNSUPPORTED_TYPE" }, 400);
    render(<App />);
    choose();
    fireEvent.error(screen.getByAltText("Förhandsvisning"));
    await screen.findByRole("alert");
    expect(screen.queryByText(/kan inte visas här än/)).not.toBeInTheDocument();
  });

  it("can send the same image again after a network error", async () => {
    analyze = offline;
    render(<App />);
    choose();
    expect(await screen.findByRole("alert")).toHaveTextContent(/Ingen kontakt med servern/);
    analyze = json(analysis);
    fireEvent.click(screen.getByText("Försök igen"));
    expect(await screen.findByDisplayValue("Trasig gatlykta")).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });
});

it("has a disabled 'Skickas snart' button: the demo sends nothing", async () => {
  render(<App />);
  choose();
  await screen.findByDisplayValue("Trasig gatlykta");
  expect(screen.getByRole("button", { name: "Skickas snart" })).toBeDisabled();
});
