// resize.test.ts reads a small JPEG fixture as bytes. Merges with node-fs.d.ts; Vitest runs the
// tests in Node, where readFileSync without an encoding returns a Buffer (a Uint8Array).
declare module "node:fs" {
  export function readFileSync(path: URL): Uint8Array<ArrayBuffer>;
}
