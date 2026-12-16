import exifr from "exifr";
import piexif from "piexifjs";
import { ApiError } from "./api";

/**
 * Makes a photo the backend can take, in the browser, before it is uploaded (docs/api-images.md).
 * The backend's limit stays 10 MB. A file at most that large, in a format the backend takes, is
 * uploaded unchanged. Anything else (an iPhone ProRAW DNG of 30 MB, say) is decoded by the
 * browser, made a JPEG of at most 4032 px, and gets back only its GPS position and capture time.
 */

/** The backend's limit (spring.servlet.multipart.max-file-size). */
export const MAX_UPLOAD_BYTES = 10 * 1024 * 1024;
/** Long edge of the resized JPEG: an iPhone's 12 MP photo keeps its size. */
export const MAX_EDGE = 4032;
const QUALITIES = [0.85, 0.75, 0.65, 0.55];
const UNREADABLE = "Bildformatet kan inte läsas. Ta bilden som JPEG eller HEIC och försök igen.";

/** What the backend takes (storage/ImageType.java). */
const BACKEND_TYPES = ["image/jpeg", "image/jpg", "image/png", "image/webp", "image/heic", "image/heif"];
/** For a file the browser has no type for (often HEIC). */
const BACKEND_NAMES = /\.(jpe?g|png|webp|hei[cf])$/i;

export type Decoded = { width: number; height: number; close(): void };
export type Drawing = { toJpeg(quality: number): Promise<Blob> };
/** The browser's image decoding and JPEG encoding; replaced in tests (jsdom has neither). */
export type Codec = {
  decode(file: Blob): Promise<Decoded>;
  draw(image: Decoded, width: number, height: number): Drawing;
};

/** Over 10 MB, or a format the backend refuses (DNG, GIF, …). */
export function needsResize(file: File): boolean {
  if (file.size > MAX_UPLOAD_BYTES) return true;
  return file.type === ""
    ? !BACKEND_NAMES.test(file.name)
    : !BACKEND_TYPES.includes(file.type.toLowerCase());
}

/**
 * Returns the file to upload: the chosen file itself, or a resized JPEG. Throws an ApiError that
 * cannot be retried if the browser cannot decode the file.
 */
export async function prepareUpload(file: File, codec: Codec = browserCodec): Promise<File> {
  if (!needsResize(file)) return file;
  const metadata = await readMetadata(file);
  let image: Decoded;
  try {
    image = await codec.decode(file);
  } catch {
    throw new ApiError(UNREADABLE, false);
  }
  try {
    const scale = Math.min(1, MAX_EDGE / Math.max(image.width, image.height));
    const width = Math.max(1, Math.round(image.width * scale));
    const height = Math.max(1, Math.round(image.height * scale));
    const drawing = codec.draw(image, width, height);
    let jpeg = new Blob();
    // Over 10 MB even at the lowest quality: the upload refuses it as before (api.ts).
    for (const quality of QUALITIES) {
      jpeg = await withMetadata(await drawing.toJpeg(quality), metadata);
      if (jpeg.size <= MAX_UPLOAD_BYTES) break;
    }
    const name = file.name.replace(/\.[^.]*$/, "") + ".jpg";
    return new File([jpeg], name, {
      type: "image/jpeg",
      lastModified: file.lastModified,
    });
  } finally {
    image.close();
  }
}

type Metadata = { latitude?: number; longitude?: number; takenAt?: string };

/** GPS and DateTimeOriginal of the original (JPEG, HEIC, DNG, …); nothing if unreadable. */
async function readMetadata(file: Blob): Promise<Metadata> {
  try {
    const tags = await exifr.parse(file, {
      pick: ["DateTimeOriginal", "GPSLatitude", "GPSLatitudeRef", "GPSLongitude", "GPSLongitudeRef"],
      reviveValues: false,
    });
    if (!tags) return {};
    const { latitude, longitude, DateTimeOriginal } = tags as Record<string, unknown>;
    const position =
      Number.isFinite(latitude) && Number.isFinite(longitude)
        ? { latitude: latitude as number, longitude: longitude as number }
        : {};
    const takenAt = typeof DateTimeOriginal === "string" ? { takenAt: DateTimeOriginal } : {};
    return { ...position, ...takenAt };
  } catch {
    return {};
  }
}

/** The JPEG with only GPS, DateTimeOriginal and Orientation 1 (the pixels are already upright). */
async function withMetadata(jpeg: Blob, { latitude, longitude, takenAt }: Metadata): Promise<Blob> {
  const gps: Record<number, unknown> = {};
  if (latitude !== undefined && longitude !== undefined) {
    gps[piexif.GPSIFD.GPSLatitudeRef] = latitude < 0 ? "S" : "N";
    gps[piexif.GPSIFD.GPSLatitude] = piexif.GPSHelper.degToDmsRational(Math.abs(latitude));
    gps[piexif.GPSIFD.GPSLongitudeRef] = longitude < 0 ? "W" : "E";
    gps[piexif.GPSIFD.GPSLongitude] = piexif.GPSHelper.degToDmsRational(Math.abs(longitude));
  }
  const exif = piexif.dump({
    "0th": { [piexif.ImageIFD.Orientation]: 1 },
    Exif: takenAt === undefined ? {} : { [piexif.ExifIFD.DateTimeOriginal]: takenAt },
    GPS: gps,
  });
  const bytes = new Uint8Array(await jpeg.arrayBuffer());
  return new Blob([replaceExif(bytes, Uint8Array.from(exif, (c) => c.charCodeAt(0)))], {
    type: "image/jpeg",
  });
}

const SOI = 0xd8;
const APP1 = 0xe1;
const SOS = 0xda;
const EXIF_HEADER = [0x45, 0x78, 0x69, 0x66, 0x00, 0x00]; // "Exif\0\0"

/**
 * The JPEG with the given EXIF (from piexif.dump) as its only EXIF segment, right after the start
 * marker. Works on the bytes, so a JPEG of several MB is not turned into a string.
 */
function replaceExif(jpeg: Uint8Array, exif: Uint8Array): Uint8Array<ArrayBuffer> {
  if (jpeg[0] !== 0xff || jpeg[1] !== SOI) throw new Error("Not a JPEG");
  const parts: Uint8Array[] = [jpeg.subarray(0, 2), segment(APP1, exif)];
  let offset = 2;
  // Copy the segments before the image data, except any EXIF segment.
  while (offset + 4 <= jpeg.length && jpeg[offset] === 0xff && jpeg[offset + 1] !== SOS) {
    const end = offset + 2 + ((jpeg[offset + 2] << 8) | jpeg[offset + 3]);
    const isExif =
      jpeg[offset + 1] === APP1 && EXIF_HEADER.every((b, i) => jpeg[offset + 4 + i] === b);
    if (!isExif) parts.push(jpeg.subarray(offset, end));
    offset = end;
  }
  parts.push(jpeg.subarray(offset));
  const out = new Uint8Array(parts.reduce((sum, part) => sum + part.length, 0));
  parts.reduce((at, part) => (out.set(part, at), at + part.length), 0);
  return out;
}

function segment(marker: number, data: Uint8Array): Uint8Array {
  const length = data.length + 2;
  return Uint8Array.of(0xff, marker, length >> 8, length & 0xff, ...data);
}

const browserCodec: Codec = {
  // "from-image" turns the pixels upright by the original's Orientation.
  decode: (file) => createImageBitmap(file, { imageOrientation: "from-image" }),
  draw(image, width, height) {
    const canvas = document.createElement("canvas");
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext("2d");
    if (!context) throw new Error("No 2D canvas");
    context.drawImage(image as ImageBitmap, 0, 0, width, height);
    return {
      toJpeg: (quality) =>
        new Promise((resolve, reject) =>
          canvas.toBlob(
            (blob) => (blob ? resolve(blob) : reject(new Error("JPEG encoding failed"))),
            "image/jpeg",
            quality,
          ),
        ),
    };
  },
};
