import type { DevicePosition } from "./api";

/** The browser's own timeout does not count while it asks the user for permission. */
const MAX_WAIT_MS = 20_000;

/** The device's position, or null if it is refused, unknown or not supported. Never rejects. */
export function devicePosition(): Promise<DevicePosition | null> {
  return new Promise((resolve) => {
    if (!navigator.geolocation) {
      resolve(null);
      return;
    }
    const timer = setTimeout(() => resolve(null), MAX_WAIT_MS);
    const finish = (position: DevicePosition | null) => {
      clearTimeout(timer);
      resolve(position);
    };
    navigator.geolocation.getCurrentPosition(
      ({ coords }) =>
        finish({
          latitude: coords.latitude,
          longitude: coords.longitude,
          accuracyMeters: coords.accuracy,
        }),
      () => finish(null),
      { enableHighAccuracy: true, timeout: 10_000, maximumAge: 60_000 },
    );
  });
}
