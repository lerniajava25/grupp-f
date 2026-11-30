import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "./App";

// jsdom has no object URLs; each call returns the next fake blob URL.
let urls: string[];
const createObjectURL = vi.fn(() => urls.shift() ?? "blob:unexpected");
const revokeObjectURL = vi.fn();

beforeEach(() => {
  urls = ["blob:first", "blob:second"];
  createObjectURL.mockClear();
  revokeObjectURL.mockClear();
  Object.assign(URL, { createObjectURL, revokeObjectURL });
  vi.spyOn(window, "alert").mockImplementation(() => {});
});

afterEach(() => {
  vi.restoreAllMocks();
});

function selectFile(container: HTMLElement, file: File) {
  const input = container.querySelector<HTMLInputElement>('input[type="file"]');
  if (!input) throw new Error("file input not found");
  fireEvent.change(input, { target: { files: [file] } });
}

const image = (name: string) => new File(["x"], name, { type: "image/png" });

describe("App image preview", () => {
  it("rejects files that are not images: no preview and no object URL", () => {
    const { container } = render(<App />);

    selectFile(container, new File(["<img src=x onerror=alert(1)>"], "evil.html", { type: "text/html" }));

    expect(createObjectURL).not.toHaveBeenCalled();
    expect(screen.queryByAltText("Förhandsvisning")).not.toBeInTheDocument();
    expect(window.alert).toHaveBeenCalledWith("Välj en bildfil.");
  });

  it("revokes the previous preview URL when a new image is selected", () => {
    const { container } = render(<App />);

    selectFile(container, image("a.png"));
    selectFile(container, image("b.png"));

    expect(revokeObjectURL).toHaveBeenCalledWith("blob:first");
    expect(screen.getByAltText("Förhandsvisning")).toHaveAttribute("src", "blob:second");
  });

  it("revokes the preview URL when the form is reset after submitting", () => {
    const { container } = render(<App />);
    selectFile(container, image("a.png"));

    const form = container.querySelector("form");
    if (!form) throw new Error("form not found");
    fireEvent.submit(form);
    fireEvent.click(screen.getByText("Skapa en ny felanmälan"));

    expect(revokeObjectURL).toHaveBeenCalledWith("blob:first");
  });
});
