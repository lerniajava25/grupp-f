import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "./App";
import { ApiError } from "./api";
import { prepareUpload } from "./resize";

// The resizing itself has its own test (resize.test.ts); here it is replaced.
vi.mock("./resize", () => ({ prepareUpload: vi.fn() }));
vi.mock("./PinMap", () => ({ default: () => null }));

const UNREADABLE = "Bildformatet kan inte läsas. Ta bilden som JPEG eller HEIC och försök igen.";
const analysis = {
  objectKey: "00000000-0000-4000-8000-000000000001",
  contentType: "image/jpeg",
  size: 1,
  latitude: null,
  longitude: null,
  capturedAt: null,
  orientation: 1,
  location: { source: "DEVICE", latitude: 59.3, longitude: 18.1, accuracyMeters: 9 },
  suggestion: { title: "Potthål", description: "Ett hål.", category: "Gator och vägar", isIssue: true },
};

const fetchMock = vi.fn<typeof fetch>(async (url) =>
  url === "/api/images/analyze"
    ? Response.json(analysis)
    : Response.json({ code: "1480", name: "Göteborg" }),
);
const getCurrentPosition = vi.fn<Geolocation["getCurrentPosition"]>((success) =>
  success({ coords: { latitude: 59.3, longitude: 18.1, accuracy: 9 } } as GeolocationPosition),
);
const resize = vi.mocked(prepareUpload);

beforeEach(() => {
  fetchMock.mockClear();
  resize.mockReset();
  resize.mockImplementation(async (file) => file);
  vi.stubGlobal("fetch", fetchMock);
  Object.assign(URL, { createObjectURL: () => "blob:photo", revokeObjectURL: vi.fn() });
  Object.defineProperty(navigator, "geolocation", {
    value: { getCurrentPosition },
    configurable: true,
  });
  vi.spyOn(window, "alert").mockImplementation(() => {});
});
afterEach(() => {
  Reflect.deleteProperty(navigator, "geolocation");
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

const dng = new File(["raw"], "IMG_0001.DNG", { type: "image/x-adobe-dng" });
const resized = new File(["jpeg"], "IMG_0001.jpg", { type: "image/jpeg" });
function choose(label: string, file: File) {
  fireEvent.change(screen.getByLabelText(label), { target: { files: [file] } });
}
const uploads = () => fetchMock.mock.calls.filter(([url]) => url === "/api/images/analyze");

describe("resizing before upload", () => {
  it("shows that the image is being resized, then uploads the resized JPEG", async () => {
    let done: (file: File) => void = () => {};
    resize.mockImplementation(() => new Promise((resolve) => (done = resolve)));
    render(<App />);

    choose("Välj bild", dng);

    expect(await screen.findByText("Förminskar bilden…")).toBeInTheDocument();
    expect(resize).toHaveBeenCalledWith(dng);
    expect(uploads()).toHaveLength(0);
    expect(screen.getByLabelText("Rubrik")).toBeDisabled();

    await act(async () => done(resized));

    await waitFor(() => expect(uploads()).toHaveLength(1));
    const form = uploads()[0][1]?.body as FormData;
    expect(form.get("file")).toBe(resized);
    expect(screen.queryByText("Förminskar bilden…")).not.toBeInTheDocument();
  });

  it("sends the device's position with a resized new photo", async () => {
    resize.mockResolvedValue(resized);
    render(<App />);

    choose("Ta foto", dng);

    await waitFor(() => expect(uploads()).toHaveLength(1));
    const form = uploads()[0][1]?.body as FormData;
    expect(form.get("file")).toBe(resized);
    expect(form.get("latitude")).toBe("59.3");
    expect(form.get("longitude")).toBe("18.1");
    expect(form.get("accuracyMeters")).toBe("9");
  });

  it("shows the error when the browser cannot read the image, and uploads nothing", async () => {
    resize.mockRejectedValue(new ApiError(UNREADABLE, false));
    render(<App />);

    choose("Välj bild", dng);

    expect(await screen.findByRole("alert")).toHaveTextContent(UNREADABLE);
    expect(screen.queryByText("Försök igen")).not.toBeInTheDocument();
    expect(uploads()).toHaveLength(0);
  });

  it("accepts a DNG even if the browser does not know its type", async () => {
    render(<App />);

    choose("Välj bild", new File(["raw"], "IMG_0001.dng", { type: "" }));

    await waitFor(() => expect(uploads()).toHaveLength(1));
    expect(window.alert).not.toHaveBeenCalled();
  });

  it("passes the chosen file to the resizing step, which leaves a small JPEG unchanged", async () => {
    const small = new File(["x"], "IMG_0002.jpg", { type: "image/jpeg" });
    render(<App />);

    choose("Välj bild", small);

    await waitFor(() => expect(uploads()).toHaveLength(1));
    expect(resize).toHaveBeenCalledWith(small);
    expect((uploads()[0][1]?.body as FormData).get("file")).toBe(small);
  });
});
