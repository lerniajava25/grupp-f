import { readFileSync } from "node:fs";

// Through a variable: Vite rewrites `new URL("…", import.meta.url)` into a web address.
const here = import.meta.url;

/** A 16×16 JPEG without any metadata, shared with the backend's metadata tests. */
export const plainJpeg: Uint8Array<ArrayBuffer> = readFileSync(
  new URL("../../../backend/src/test/resources/metadata/jpeg-without-exif.jpg", here),
);
