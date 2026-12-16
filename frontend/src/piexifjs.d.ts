// piexifjs has no types of its own. Only what KommunFix uses (resize.ts and its test) is declared.
// JPEGs are "binary strings": one character per byte.
declare module "piexifjs" {
  type Rational = [number, number];
  type Ifd = Record<number, unknown>;
  type ExifDict = {
    "0th"?: Ifd;
    Exif?: Ifd;
    GPS?: Ifd;
    Interop?: Ifd;
    "1st"?: Ifd;
    thumbnail?: string | null;
  };
  type LoadedExif = Required<Omit<ExifDict, "thumbnail">> & { thumbnail: string | null };

  const piexif: {
    dump(exif: ExifDict): string;
    insert(exif: string, jpeg: string): string;
    load(jpeg: string): LoadedExif;
    ImageIFD: Record<"Make" | "Model" | "Software" | "Orientation", number>;
    ExifIFD: Record<"DateTimeOriginal" | "LensModel", number>;
    GPSIFD: Record<"GPSLatitudeRef" | "GPSLatitude" | "GPSLongitudeRef" | "GPSLongitude", number>;
    GPSHelper: { degToDmsRational(degrees: number): [Rational, Rational, Rational] };
  };
  export default piexif;
}
