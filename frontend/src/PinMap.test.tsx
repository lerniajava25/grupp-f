import { fireEvent, render } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import PinMap from "./PinMap";

const center = { latitude: 57.7, longitude: 11.9 };

it("has no pin until the user presses the map, and then gives that position", () => {
  const onChange = vi.fn();
  const { container } = render(<PinMap center={center} position={null} onChange={onChange} />);
  expect(container.querySelector(".pin")).toBeNull();

  fireEvent.click(container.querySelector(".leaflet-container")!);

  expect(onChange).toHaveBeenCalledWith({
    latitude: expect.closeTo(57.7, 1),
    longitude: expect.closeTo(11.9, 1),
  });
});

it("shows the pin at the position", () => {
  const { container } = render(<PinMap center={center} position={center} onChange={vi.fn()} />);
  expect(container.querySelector(".pin")).not.toBeNull();
});
