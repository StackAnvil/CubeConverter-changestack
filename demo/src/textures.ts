import type { Pack } from "./files";

export function textureURL(pack: Pack, path: string) {
  if (pack.tiles && Object.hasOwn(pack.tiles, path)) path = pack.tiles[path];
  path = path.replace(/\.(png|jpe?g|tga)$/i, (suffix) => suffix.toLowerCase());
  const resource = path.match(/^([^:]+):(.+)$/);
  if (resource) {
    const url = pack.paths?.[`assets/${resource[1]}/textures/${resource[2]}`];
    if (url) return url;
    path = resource[2];
  }
  const exact = pack.paths?.[path];
  if (exact) return exact;
  const file = path.split("/").pop();
  const explicit = /\.(png|jpe?g|tga)$/.test(path);
  const matches = pack.textures.filter(({ label, url }) => {
    // A loose file selected alongside a model has no pack directory to match.
    if (label.includes("/") || (pack.paths && !pack.looseTextures?.has(url))) return false;
    const name = label;
    return (
      name.replace(/\.(png|jpe?g|tga)$/i, (suffix) => (explicit ? suffix.toLowerCase() : "")) === file
    );
  });
  return matches.length === 1 ? matches[0].url : undefined;
}

// The browser expands single-channel images to opaque RGB. Indexed PNGs and
// explicit transparency already carry their own opacity, even on a gray image.
export function singleChannel(bytes: Uint8Array) {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  if (bytes.length > 32 && view.getUint32(0) === 0x89504e47 && view.getUint32(4) === 0x0d0a1a0a) {
    if (bytes[25] !== 0) return false; // IHDR color type
    for (let i = 33; i + 12 <= bytes.length; i += 12 + view.getUint32(i)) {
      const type = view.getUint32(i + 4);
      if (type === 0x74524e53) return false; // tRNS
      if (type === 0x49444154) return true; // IDAT
    }
  }
  if (bytes[0] !== 0xff || bytes[1] !== 0xd8) return false;
  // JPEG frame headers specify the component count after precision and dimensions.
  for (let i = 2; bytes[i] === 0xff; ) {
    while (bytes[i] === 0xff) i++;
    const marker = bytes[i++];
    if (marker === 0xda || marker === 0xd9 || i + 2 > bytes.length) break;
    const length = view.getUint16(i);
    if (length < 2 || i + length > bytes.length) break;
    if (marker >= 0xc0 && marker <= 0xc2) return length >= 8 && bytes[i + 7] === 1;
    i += length;
  }
  return false;
}
