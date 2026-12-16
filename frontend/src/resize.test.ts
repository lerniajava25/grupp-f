import exifr from "exifr";
import piexif from "piexifjs";
import { describe, expect, it, vi } from "vitest";
import { ApiError } from "./api";
import { plainJpeg } from "./test/fixtures";
import { MAX_EDGE, MAX_UPLOAD_BYTES, needsResize, prepareUpload, type Codec } from "./resize";

const MB = 1024 * 1024;
const UNREADABLE = "Bildformatet kan inte läsas. Ta bilden som JPEG eller HEIC och försök igen.";

const asBinary = (bytes: Uint8Array) => Array.from(bytes, (b) => String.fromCharCode(b)).join("");
const asBytes = (binary: string) => Uint8Array.from(binary, (c) => c.charCodeAt(0));
const bytesOf = async (blob: Blob) => new Uint8Array(await blob.arrayBuffer());

/** Pads a JPEG with zeros after its end, so that it has the given size and stays readable. */
function padded(jpeg: Uint8Array, size: number): Uint8Array<ArrayBuffer> {
  const out = new Uint8Array(Math.max(size, jpeg.length));
  out.set(jpeg);
  return out;
}

type Photo = {
  size?: number;
  name?: string;
  type?: string;
  takenAt?: string | null;
  latitude?: number | null;
  longitude?: number | null;
};

/** A photo as a phone saves it: GPS, capture time, orientation, and camera details. */
function photo({
  size = 0,
  name = "IMG_0001.DNG",
  type = "image/x-adobe-dng",
  takenAt = "2026:11:20 14:30:15",
  latitude = 57.7066,
  longitude = 11.9668,
}: Photo = {}): File {
  const gps: Record<number, unknown> = {};
  if (latitude !== null && longitude !== null) {
    gps[piexif.GPSIFD.GPSLatitudeRef] = latitude < 0 ? "S" : "N";
    gps[piexif.GPSIFD.GPSLatitude] = piexif.GPSHelper.degToDmsRational(Math.abs(latitude));
    gps[piexif.GPSIFD.GPSLongitudeRef] = longitude < 0 ? "W" : "E";
    gps[piexif.GPSIFD.GPSLongitude] = piexif.GPSHelper.degToDmsRational(Math.abs(longitude));
  }
  const exif: Record<number, unknown> = { [piexif.ExifIFD.LensModel]: "iPhone 15 Pro back camera" };
  if (takenAt !== null) exif[piexif.ExifIFD.DateTimeOriginal] = takenAt;
  const dump = piexif.dump({
    "0th": {
      [piexif.ImageIFD.Make]: "Apple",
      [piexif.ImageIFD.Model]: "iPhone 15 Pro",
      [piexif.ImageIFD.Software]: "18.1",
      [piexif.ImageIFD.Orientation]: 6,
    },
    Exif: exif,
    GPS: gps,
  });
  const jpeg = asBytes(piexif.insert(dump, asBinary(plainJpeg)));
  return new File([padded(jpeg, size)], name, { type });
}

/**
 * Plays the browser: "decodes" an image of the given size and "encodes" JPEGs (the plain fixture,
 * padded to the size the quality gives). Records what was drawn and which qualities were tried.
 */
function fakeCodec(width: number, height: number, sizeAt: (quality: number) => number = () => MB) {
  const drawn: [number, number][] = [];
  const qualities: number[] = [];
  const close = vi.fn();
  const codec: Codec = {
    decode: vi.fn(async () => ({ width, height, close })),
    draw: (_image, w, h) => {
      drawn.push([w, h]);
      return {
        toJpeg: async (quality) => {
          qualities.push(quality);
          return new Blob([padded(plainJpeg, sizeAt(quality))], { type: "image/jpeg" });
        },
      };
    },
  };
  return { codec, drawn, qualities, close };
}

const metadataOf = async (file: Blob) => piexif.load(asBinary(await bytesOf(file)));

describe("needsResize", () => {
  it.each([
    ["a JPEG", "IMG.jpg", "image/jpeg"],
    ["a JPEG called image/jpg", "IMG.jpg", "image/jpg"],
    ["a PNG", "IMG.png", "image/png"],
    ["a WebP", "IMG.webp", "image/webp"],
    ["a HEIC", "IMG.HEIC", "image/heic"],
    ["a HEIF", "IMG.heif", "image/heif"],
    ["a HEIC the browser has no type for", "IMG.HEIC", ""],
  ])("leaves %s of at most 10 MB alone", (_, name, type) => {
    expect(needsResize(new File([padded(plainJpeg, 10)], name, { type }))).toBe(false);
  });

  it("leaves a file of exactly 10 MB alone, as the backend takes it", () => {
    const file = new File([padded(plainJpeg, MAX_UPLOAD_BYTES)], "IMG.jpg", { type: "image/jpeg" });
    expect(MAX_UPLOAD_BYTES).toBe(10 * MB);
    expect(needsResize(file)).toBe(false);
  });

  it("resizes a file over 10 MB", () => {
    const file = new File([padded(plainJpeg, 10 * MB + 1)], "IMG.jpg", { type: "image/jpeg" });
    expect(needsResize(file)).toBe(true);
  });

  it.each([
    ["a DNG (iPhone ProRAW)", "IMG.DNG", "image/x-adobe-dng"],
    ["a DNG the browser has no type for", "IMG.dng", ""],
    ["a GIF", "IMG.gif", "image/gif"],
  ])("converts %s, which the backend does not take, even when it is small", (_, name, type) => {
    expect(needsResize(new File([padded(plainJpeg, 10)], name, { type }))).toBe(true);
  });
});

describe("prepareUpload", () => {
  it("passes a small JPEG through unchanged, without decoding it", async () => {
    const original = new File([plainJpeg], "IMG_0001.jpg", { type: "image/jpeg" });
    const { codec } = fakeCodec(16, 16);

    expect(await prepareUpload(original, codec)).toBe(original);
    expect(codec.decode).not.toHaveBeenCalled();
  });

  it("makes a large photo a JPEG under 10 MB with the long edge at most 4032 px", async () => {
    const original = photo({ size: 32 * MB });
    const { codec, drawn, qualities, close } = fakeCodec(8064, 6048, () => 4 * MB);

    const result = await prepareUpload(original, codec);

    expect(drawn).toEqual([[MAX_EDGE, 3024]]);
    expect(MAX_EDGE).toBe(4032);
    expect(qualities).toEqual([0.85]);
    expect(result.size).toBeLessThanOrEqual(MAX_UPLOAD_BYTES);
    expect(result.type).toBe("image/jpeg");
    expect(result.name).toBe("IMG_0001.jpg");
    expect(close).toHaveBeenCalled();
  });

  it("scales a portrait photo by its long edge", async () => {
    const { codec, drawn } = fakeCodec(6048, 8064);
    await prepareUpload(photo({ size: 32 * MB }), codec);
    expect(drawn).toEqual([[3024, MAX_EDGE]]);
  });

  it("never enlarges a small image (a DNG under 10 MB)", async () => {
    const { codec, drawn } = fakeCodec(2000, 1500);
    const result = await prepareUpload(photo({ size: 2 * MB }), codec);
    expect(drawn).toEqual([[2000, 1500]]);
    expect(result.type).toBe("image/jpeg");
  });

  it("lowers the quality in steps until the JPEG is under 10 MB", async () => {
    const sizes: Record<number, number> = { 0.85: 14 * MB, 0.75: 12 * MB, 0.65: 9 * MB };
    const { codec, qualities } = fakeCodec(8064, 6048, (quality) => sizes[quality] ?? MB);

    const result = await prepareUpload(photo({ size: 32 * MB }), codec);

    expect(qualities).toEqual([0.85, 0.75, 0.65]);
    expect(result.size).toBeLessThanOrEqual(MAX_UPLOAD_BYTES);
  });

  it("stops at quality 0.55", async () => {
    const { codec, qualities } = fakeCodec(8064, 6048, () => 11 * MB);
    await prepareUpload(photo({ size: 32 * MB }), codec);
    expect(qualities).toEqual([0.85, 0.75, 0.65, 0.55]);
  });

  it("keeps the GPS position and the capture time", async () => {
    const { codec } = fakeCodec(8064, 6048);

    const result = await prepareUpload(photo({ size: 32 * MB }), codec);

    const gps = await exifr.gps(result);
    expect(gps?.latitude).toBeCloseTo(57.7066, 6);
    expect(gps?.longitude).toBeCloseTo(11.9668, 6);
    const tags = await exifr.parse(result, { pick: ["DateTimeOriginal"], reviveValues: false });
    expect(tags?.DateTimeOriginal).toBe("2026:11:20 14:30:15");
  });

  it("keeps a position south of the equator and west of Greenwich", async () => {
    const { codec } = fakeCodec(8064, 6048);
    const original = photo({ size: 32 * MB, latitude: -33.8568, longitude: -70.6483 });

    const gps = await exifr.gps(await prepareUpload(original, codec));

    expect(gps?.latitude).toBeCloseTo(-33.8568, 6);
    expect(gps?.longitude).toBeCloseTo(-70.6483, 6);
  });

  it("removes every other EXIF tag (camera, lens, software) and sets Orientation to 1", async () => {
    const { codec } = fakeCodec(8064, 6048);

    const metadata = await metadataOf(await prepareUpload(photo({ size: 32 * MB }), codec));

    const { Orientation } = piexif.ImageIFD;
    const ExifIFDPointer = 34665; // the pointers to the Exif and GPS directories
    const GPSIFDPointer = 34853;
    expect(Object.keys(metadata["0th"]).map(Number).sort()).toEqual(
      [Orientation, ExifIFDPointer, GPSIFDPointer].sort(),
    );
    expect(metadata["0th"][Orientation]).toBe(1);
    expect(Object.keys(metadata.Exif).map(Number)).toEqual([piexif.ExifIFD.DateTimeOriginal]);
    expect(Object.keys(metadata.GPS).map(Number).sort()).toEqual(
      [
        piexif.GPSIFD.GPSLatitudeRef,
        piexif.GPSIFD.GPSLatitude,
        piexif.GPSIFD.GPSLongitudeRef,
        piexif.GPSIFD.GPSLongitude,
      ].sort(),
    );
    expect(metadata["1st"]).toEqual({});
    expect(metadata.thumbnail).toBeNull();
  });

  it("replaces EXIF that the encoder wrote, so there is only one EXIF segment", async () => {
    const withCamera = await bytesOf(photo());
    const codec: Codec = {
      decode: async () => ({ width: 100, height: 100, close: () => {} }),
      draw: () => ({ toJpeg: async () => new Blob([withCamera], { type: "image/jpeg" }) }),
    };

    const result = await bytesOf(await prepareUpload(photo({ size: 32 * MB, takenAt: null }), codec));

    const metadata = piexif.load(asBinary(result));
    expect(metadata["0th"][piexif.ImageIFD.Make]).toBeUndefined();
    expect(metadata.Exif).toEqual({});
    const exifSegments = asBinary(result).split("\xff\xe1").length - 1;
    expect(exifSegments).toBe(1);
  });

  it("writes no GPS and no time when the original has none", async () => {
    const { codec } = fakeCodec(8064, 6048);
    const original = photo({ size: 32 * MB, takenAt: null, latitude: null, longitude: null });

    const metadata = await metadataOf(await prepareUpload(original, codec));

    expect(metadata.GPS).toEqual({});
    expect(metadata.Exif).toEqual({});
    expect(metadata["0th"][piexif.ImageIFD.Orientation]).toBe(1);
  });

  it("still resizes an image whose metadata cannot be read", async () => {
    const { codec, drawn } = fakeCodec(8064, 6048);
    const original = new File([new Uint8Array(11 * MB)], "IMG.jpg", { type: "image/jpeg" });

    const metadata = await metadataOf(await prepareUpload(original, codec));

    expect(drawn).toEqual([[MAX_EDGE, 3024]]);
    expect(metadata.GPS).toEqual({});
  });

  it("gives a Swedish error when the browser cannot decode the file", async () => {
    const codec: Codec = {
      decode: async () => {
        throw new DOMException("The source image could not be decoded.", "InvalidStateError");
      },
      draw: () => {
        throw new Error("not reached");
      },
    };

    const error = await prepareUpload(photo({ size: 32 * MB }), codec).catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).message).toBe(UNREADABLE);
    expect((error as ApiError).canRetry).toBe(false);
  });

  it("releases the decoded image when encoding fails", async () => {
    const { codec, close } = fakeCodec(8064, 6048, () => {
      throw new Error("canvas failed");
    });
    await expect(prepareUpload(photo({ size: 32 * MB }), codec)).rejects.toThrow();
    expect(close).toHaveBeenCalled();
  });
});

/**
 * The backend uses the device's position only for a photo taken at most 15 minutes before the
 * upload (LocationResolver), reading DateTimeOriginal as Swedish time when there is no offset
 * (MetadataService). Resizing must not change that answer.
 */
describe("the 15-minute rule after resizing", () => {
  const SWEDEN = new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Europe/Stockholm",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hourCycle: "h23",
  });
  /** An instant as EXIF DateTimeOriginal in Swedish local time: "2026:12:16 18:05:00". */
  const swedishExifTime = (instant: number) =>
    SWEDEN.format(new Date(instant)).replace(/-/g, ":").replace(",", "");
  /** Reads DateTimeOriginal as the backend does without an offset: as Swedish time. */
  function asBackendReads(exifTime: string): number {
    const [date, time] = exifTime.split(" ");
    const iso = `${date.replace(/:/g, "-")}T${time}`;
    const instant = ["+01:00", "+02:00"]
      .map((offset) => Date.parse(iso + offset))
      .find((candidate) => swedishExifTime(candidate) === exifTime);
    if (instant === undefined) throw new Error(`not a Swedish time: ${exifTime}`);
    return instant;
  }
  const MAX_AGE = 15 * 60 * 1000;

  async function ageAfterResize(minutesAgo: number) {
    const now = Date.now();
    const takenAt = swedishExifTime(now - minutesAgo * 60 * 1000);
    const { codec } = fakeCodec(8064, 6048);
    const result = await prepareUpload(photo({ size: 32 * MB, takenAt }), codec);
    const tags = await exifr.parse(result, { pick: ["DateTimeOriginal"], reviveValues: false });
    expect(asBackendReads(tags.DateTimeOriginal)).toBe(asBackendReads(takenAt));
    return now - asBackendReads(tags.DateTimeOriginal);
  }

  it("a photo taken 5 minutes ago is still new, so the device's position is used", async () => {
    expect(await ageAfterResize(5)).toBeLessThanOrEqual(MAX_AGE);
  });

  it("a photo taken 20 minutes ago is still old, so the device's position is not used", async () => {
    expect(await ageAfterResize(20)).toBeGreaterThan(MAX_AGE);
  });
});
