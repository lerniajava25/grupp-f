import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { devicePosition } from "./geolocation";

const getCurrentPosition = vi.fn<Geolocation["getCurrentPosition"]>();
beforeEach(() => {
  Object.defineProperty(navigator, "geolocation", {
    value: { getCurrentPosition },
    configurable: true,
  });
});
afterEach(() => {
  vi.useRealTimers();
  getCurrentPosition.mockReset();
  Reflect.deleteProperty(navigator, "geolocation");
});

it("gives the position with its accuracy", async () => {
  getCurrentPosition.mockImplementation((success) =>
    success({ coords: { latitude: 57.7, longitude: 11.9, accuracy: 12 } } as GeolocationPosition),
  );
  expect(await devicePosition()).toEqual({ latitude: 57.7, longitude: 11.9, accuracyMeters: 12 });
});

it("gives null when the user says no", async () => {
  getCurrentPosition.mockImplementation((_, error) => error?.({ code: 1 } as GeolocationPositionError));
  expect(await devicePosition()).toBeNull();
});

it("gives null when the question is never answered, so the upload does not hang", async () => {
  vi.useFakeTimers();
  const position = devicePosition();
  await vi.advanceTimersByTimeAsync(20_000);
  expect(await position).toBeNull();
});

it("gives null in a browser without geolocation", async () => {
  Reflect.deleteProperty(navigator, "geolocation");
  expect(await devicePosition()).toBeNull();
});
